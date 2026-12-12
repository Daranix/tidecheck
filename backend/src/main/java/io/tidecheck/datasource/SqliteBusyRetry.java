package io.tidecheck.datasource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Retries a database write when SQLite reports the database is busy.
 *
 * <p>SQLite serializes writers: a second writer gets {@code SQLITE_BUSY} once its
 * {@code busy_timeout} expires. A short, bounded backoff lets the competing transaction finish
 * instead of losing the batch.
 */
@ApplicationScoped
public class SqliteBusyRetry {

    @FunctionalInterface
    public interface Attempt<T> {
        T run() throws Exception;
    }

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private static final int SQLITE_BUSY = 5;
    private static final int SQLITE_LOCKED = 6;
    private static final int MAX_CAUSE_DEPTH = 16;

    private final int maxAttempts;
    private final Duration initialBackoff;
    private final Duration maxBackoff;
    private final Sleeper sleeper;

    @Inject
    public SqliteBusyRetry(
            @ConfigProperty(name = "tidecheck.scan.persist-max-attempts", defaultValue = "3") int maxAttempts,
            @ConfigProperty(name = "tidecheck.scan.persist-retry-initial-backoff", defaultValue = "PT0.2S")
                    Duration initialBackoff,
            @ConfigProperty(name = "tidecheck.scan.persist-retry-max-backoff", defaultValue = "PT2S")
                    Duration maxBackoff) {
        this(maxAttempts, initialBackoff, maxBackoff, Thread::sleep);
    }

    public SqliteBusyRetry(int maxAttempts, Duration initialBackoff, Duration maxBackoff, Sleeper sleeper) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialBackoff = initialBackoff == null || initialBackoff.isNegative() ? Duration.ZERO : initialBackoff;
        this.maxBackoff = maxBackoff == null || maxBackoff.isNegative() ? this.initialBackoff : maxBackoff;
        this.sleeper = sleeper;
    }

    /**
     * Runs {@code attempt}, retrying only SQLite busy failures with exponential backoff until
     * {@code maxAttempts} is reached. The last failure is always propagated, never swallowed.
     */
    public <T> T call(Attempt<T> attempt) {
        Duration backoff = initialBackoff;
        for (int attemptNumber = 1;; attemptNumber++) {
            try {
                return attempt.run();
            } catch (Exception failure) {
                if (attemptNumber >= maxAttempts || !isBusy(failure)) {
                    throw propagate(failure);
                }
                sleep(backoff);
                backoff = nextBackoff(backoff);
            }
        }
    }

    private Duration nextBackoff(Duration current) {
        Duration doubled;
        try {
            doubled = current.multipliedBy(2);
        } catch (ArithmeticException overflow) {
            return maxBackoff;
        }
        return doubled.compareTo(maxBackoff) > 0 ? maxBackoff : doubled;
    }

    private void sleep(Duration backoff) {
        if (sleeper == null || backoff.isZero()) {
            return;
        }
        try {
            sleeper.sleep(Math.max(0, backoff.toMillis()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry a busy database write", interrupted);
        }
    }

    /** Walks the cause chain so a wrapped Hibernate/JDBC busy failure is recognized. */
    public static boolean isBusy(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof SQLException sql && isBusyCode(sql.getErrorCode())) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String upper = message.toUpperCase(Locale.ROOT);
                if (upper.contains("SQLITE_BUSY") || upper.contains("SQLITE_LOCKED")
                        || upper.contains("DATABASE IS LOCKED") || upper.contains("DATABASE TABLE IS LOCKED")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isBusyCode(int code) {
        return code == SQLITE_BUSY || code == SQLITE_LOCKED;
    }

    private static RuntimeException propagate(Exception failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new RuntimeException(failure.getMessage(), failure);
    }
}
