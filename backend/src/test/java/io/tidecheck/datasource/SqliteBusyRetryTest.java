package io.tidecheck.datasource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression guard for SQLite write contention: two writers on the same database file must not
 * lose the second write to {@code SQLITE_BUSY}. Retries are bounded and a busy failure is never
 * swallowed when they are exhausted.
 */
class SqliteBusyRetryTest {

    @TempDir
    Path tempDir;

    private String url() {
        // A short busy_timeout makes the contention surface fast instead of blocking for 10s.
        return "jdbc:sqlite:" + tempDir.resolve("contention.db")
                + "?journal_mode=WAL&busy_timeout=50";
    }

    @Test
    void secondWriterSucceedsAfterRetryingWhileTheFirstHoldsTheLock() throws Exception {
        String url = url();
        try (Connection setup = DriverManager.getConnection(url);
                Statement statement = setup.createStatement()) {
            statement.execute("create table t (id integer primary key autoincrement, v text)");
        }

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Throwable> holderFailure = new AtomicReference<>();
        Thread holder = new Thread(() -> {
            try (Connection writer = DriverManager.getConnection(url)) {
                writer.setAutoCommit(false);
                try (Statement statement = writer.createStatement()) {
                    statement.executeUpdate("insert into t (v) values ('first')");
                }
                locked.countDown();
                release.await(10, TimeUnit.SECONDS);
                writer.commit();
            } catch (Throwable failure) {
                holderFailure.set(failure);
                locked.countDown();
            }
        });
        holder.start();
        assertTrue(locked.await(10, TimeUnit.SECONDS), "the first writer should hold the write lock");

        Thread releaser = new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            release.countDown();
        });
        releaser.start();

        SqliteBusyRetry retry = new SqliteBusyRetry(
                20, Duration.ofMillis(25), Duration.ofMillis(200), Thread::sleep);
        try (Connection contender = DriverManager.getConnection(url)) {
            int inserted = retry.call(() -> {
                try (Statement statement = contender.createStatement()) {
                    return statement.executeUpdate("insert into t (v) values ('second')");
                }
            });
            assertEquals(1, inserted);
        } finally {
            release.countDown();
            holder.join(10_000);
            releaser.join(10_000);
        }
        if (holderFailure.get() != null) {
            throw new AssertionError("the first writer failed", holderFailure.get());
        }

        try (Connection verification = DriverManager.getConnection(url);
                Statement statement = verification.createStatement();
                ResultSet rows = statement.executeQuery("select count(*) from t")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1), "both writes must be durable");
        }
    }

    @Test
    void exhaustedRetriesSurfaceTheBusyFailureInsteadOfDroppingTheWrite() throws Exception {
        String url = url();
        try (Connection setup = DriverManager.getConnection(url);
                Statement statement = setup.createStatement()) {
            statement.execute("create table t (id integer primary key autoincrement, v text)");
        }
        try (Connection holder = DriverManager.getConnection(url)) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.executeUpdate("insert into t (v) values ('first')");
            }
            SqliteBusyRetry retry = new SqliteBusyRetry(
                    3, Duration.ofMillis(10), Duration.ofMillis(10), millis -> {
                    });
            try (Connection contender = DriverManager.getConnection(url)) {
                RuntimeException failure = assertThrows(RuntimeException.class, () -> retry.call(() -> {
                    try (Statement statement = contender.createStatement()) {
                        return statement.executeUpdate("insert into t (v) values ('second')");
                    }
                }));
                assertTrue(SqliteBusyRetry.isBusy(failure), String.valueOf(failure.getMessage()));
            }
        }
    }

    @Test
    void nonBusyFailuresAreNotRetried() {
        AtomicInteger attempts = new AtomicInteger();
        SqliteBusyRetry retry = new SqliteBusyRetry(
                5, Duration.ZERO, Duration.ZERO, millis -> {
                    throw new AssertionError("a non-busy failure must not sleep");
                });

        RuntimeException failure = assertThrows(RuntimeException.class, () -> retry.call(() -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("boom");
        }));

        assertEquals(1, attempts.get());
        assertEquals("boom", failure.getMessage());
    }

    @Test
    void busyFailuresAreRetriedAtMostMaxAttemptsTimes() {
        AtomicInteger attempts = new AtomicInteger();
        SqliteBusyRetry retry = new SqliteBusyRetry(4, Duration.ZERO, Duration.ZERO, millis -> {
        });

        assertThrows(RuntimeException.class, () -> retry.call(() -> {
            attempts.incrementAndGet();
            throw new SQLException("[SQLITE_BUSY] The database file is locked");
        }));

        assertEquals(4, attempts.get());
    }

    @Test
    void backoffGrowsExponentiallyWithinTheCap() {
        List<Long> sleeps = new ArrayList<>();
        SqliteBusyRetry retry = new SqliteBusyRetry(
                5, Duration.ofMillis(10), Duration.ofMillis(40), sleeps::add);

        assertThrows(RuntimeException.class, () -> retry.call(() -> {
            throw new SQLException("[SQLITE_BUSY] The database file is locked");
        }));

        assertEquals(List.of(10L, 20L, 40L, 40L), sleeps);
    }

    @Test
    void detectsBusyInAWrappedCauseChain() {
        SQLException busy = new SQLException("The database file is locked", null, 5);
        RuntimeException wrapped = new RuntimeException("could not execute statement", busy);

        assertTrue(SqliteBusyRetry.isBusy(wrapped));
    }
}
