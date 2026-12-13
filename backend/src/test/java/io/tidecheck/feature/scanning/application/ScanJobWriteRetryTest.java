package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.tidecheck.datasource.SqliteBusyRetry;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.ScanOutcome;
import io.tidecheck.feature.scheduling.application.WorkerIdentity;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * S3: scan_jobs writes retry SQLite contention with the same bounded backoff as findings.
 * The retry must wrap the transaction boundary, so every attempt opens a fresh transaction
 * instead of reusing a rolled-back one, and the final failure is never swallowed.
 */
class ScanJobWriteRetryTest {

    private static final UUID IMAGE_ID = UUID.randomUUID();
    private static final UUID JOB_ID = UUID.randomUUID();
    private static final List<String> SCANNERS = List.of("trivy");

    private AtomicInteger transactionStarts;
    private ScanJobService service;

    @BeforeEach
    void setUp() {
        transactionStarts = new AtomicInteger();
        ScanJobService.NewTransaction transactions = new ScanJobService.NewTransaction() {
            @Override
            public <T> T call(Supplier<T> work) {
                transactionStarts.incrementAndGet();
                return work.get();
            }
        };
        service = new ScanJobService(
                mock(WorkerIdentity.class),
                null,
                Duration.ofHours(2),
                new SqliteBusyRetry(3, Duration.ZERO, Duration.ZERO, millis -> {
                }),
                transactions);
    }

    @Test
    void retriesABusyWriteInAFreshTransactionUntilItSucceeds() {
        AtomicInteger attempts = new AtomicInteger();

        String result = service.writeWithRetry(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw busy();
            }
            return "persisted";
        });

        assertEquals("persisted", result);
        assertEquals(3, attempts.get());
        assertEquals(3, transactionStarts.get(), "every attempt must open its own transaction");
    }

    @Test
    void givesUpAfterTheConfiguredAttemptsAndPropagatesTheBusyFailure() {
        AtomicInteger attempts = new AtomicInteger();

        RuntimeException failure = assertThrows(RuntimeException.class, () -> service.writeWithRetry(() -> {
            attempts.incrementAndGet();
            throw busy();
        }));

        assertTrue(SqliteBusyRetry.isBusy(failure), String.valueOf(failure.getMessage()));
        assertEquals(3, attempts.get());
        assertEquals(3, transactionStarts.get());
    }

    @Test
    void doesNotRetryANonBusyFailure() {
        AtomicInteger attempts = new AtomicInteger();
        IllegalStateException busyLookingButNot = new IllegalStateException("constraint violation");

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.writeWithRetry(() -> {
                    attempts.incrementAndGet();
                    throw busyLookingButNot;
                }));

        assertSame(busyLookingButNot, thrown);
        assertEquals(1, attempts.get());
        assertEquals(1, transactionStarts.get());
    }

    @Test
    void enqueueIsRetriedWhenTheWriteIsBusy() {
        ScanJobService spied = spy(service);
        ScanJob job = new ScanJob();
        doThrow(busy()).doReturn(new ScanJobService.Enqueued(job, List.of()))
                .when(spied).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);

        assertSame(job, spied.enqueue(IMAGE_ID, SCANNERS, "user", null));

        verify(spied, times(2)).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);
    }

    @Test
    void claimIsRetriedWhenTheWriteIsBusy() {
        ScanJobService spied = spy(service);
        ScanJob job = new ScanJob();
        doThrow(busy()).doReturn(List.of(job)).when(spied).claimQueuedInTransaction(5);

        assertEquals(List.of(job), spied.claimQueued(5));

        verify(spied, times(2)).claimQueuedInTransaction(5);
    }

    @Test
    void finishIsRetriedWhenTheWriteIsBusy() {
        ScanJobService spied = spy(service);
        byte[] raw = new byte[0];
        ScanOutcome outcome = ScanOutcome.none();
        List<String> warnings = List.of("warning");
        doThrow(busy()).doNothing()
                .when(spied).finishInTransaction(JOB_ID, raw, outcome, warnings);

        spied.finish(JOB_ID, raw, outcome, warnings);

        verify(spied, times(2)).finishInTransaction(JOB_ID, raw, outcome, warnings);
    }

    @Test
    void enqueueRetriesOnceWhenAConcurrentRelaunchWonTheActiveSlot() {
        ScanJobService spied = spy(service);
        ScanJob job = new ScanJob();
        doThrow(activeConflict()).doReturn(new ScanJobService.Enqueued(job, List.of()))
                .when(spied).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);

        assertSame(job, spied.enqueue(IMAGE_ID, SCANNERS, "user", null));

        verify(spied, times(2)).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);
    }

    @Test
    void enqueueDoesNotRetryAnOrdinaryFailure() {
        ScanJobService spied = spy(service);
        doThrow(new IllegalStateException("boom"))
                .when(spied).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);

        assertThrows(IllegalStateException.class,
                () -> spied.enqueue(IMAGE_ID, SCANNERS, "user", null));

        verify(spied, times(1)).enqueueInTransaction(IMAGE_ID, SCANNERS, "user", null);
    }

    private static RuntimeException activeConflict() {
        return new RuntimeException(
                "could not execute statement",
                new SQLException("duplicate key value violates unique constraint", "23505"));
    }

    private static RuntimeException busy() {
        return new RuntimeException(
                "could not execute statement",
                new SQLException("[SQLITE_BUSY] The database file is locked", null, 5));
    }
}
