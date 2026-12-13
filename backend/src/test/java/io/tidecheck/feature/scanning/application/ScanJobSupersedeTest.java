package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.ScanOutcome;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * S4/S5 decisions: a superseded job is terminal and never resurrected by its worker, and the
 * single-active-scan guard is recognised on both dialects so a losing re-launch can retry in a
 * fresh transaction instead of failing the request.
 */
class ScanJobSupersedeTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final UUID IMAGE_ID = UUID.randomUUID();

    @Test
    void queuedAndRunningAreTheOnlyActiveStatuses() {
        assertTrue(ScanJob.Status.QUEUED.isActive());
        assertTrue(ScanJob.Status.RUNNING.isActive());

        assertFalse(ScanJob.Status.COMPLETED.isActive());
        assertFalse(ScanJob.Status.FAILED.isActive());
        assertFalse(ScanJob.Status.CANCELLED.isActive());

        assertTrue(ScanJob.Status.CANCELLED.isFinished());
        assertTrue(ScanJob.Status.COMPLETED.isFinished());
        assertTrue(ScanJob.Status.FAILED.isFinished());
    }

    @Test
    void cancelledJobIsNeverOverwrittenByItsWorker() {
        ScanJob job = job(ScanJob.Status.CANCELLED);

        ScanJobService.Finish finish = ScanJobService.finishOf(
                job, new byte[] {1}, new ScanOutcome(1, 0), List.of("warning"), NOW);

        assertNull(finish);
    }

    @Test
    void runningJobFinishCarriesTheWorkerOutcome() {
        ScanJob job = job(ScanJob.Status.RUNNING);

        ScanJobService.Finish finish = ScanJobService.finishOf(
                job, new byte[] {1}, new ScanOutcome(1, 0), List.of("warning"), NOW);

        assertEquals(ScanJob.Status.COMPLETED, finish.status());
        assertSame(NOW, finish.finishedAt());
    }

    @Test
    void uniqueViolationFromEitherDialectIsAnActiveScanConflict() {
        assertTrue(ScanJobService.isActiveScanConflict(new RuntimeException(
                "could not execute statement", new SQLException("duplicate key", "23505"))));
        assertTrue(ScanJobService.isActiveScanConflict(new RuntimeException(
                "could not execute statement",
                new SQLException("UNIQUE constraint failed: scan_jobs.image_id"))));
        assertTrue(ScanJobService.isActiveScanConflict(new IllegalStateException(
                "duplicate key value violates unique constraint \"scan_jobs_one_active_per_image_idx\"")));
    }

    @Test
    void ordinaryFailuresAreNotActiveScanConflicts() {
        assertFalse(ScanJobService.isActiveScanConflict(new IllegalStateException("database is locked")));
        assertFalse(ScanJobService.isActiveScanConflict(null));
    }

    @Test
    void enqueueCancelsTheSupersededLocalRun() {
        ScanRunRegistry runs = new ScanRunRegistry();
        ScanJobService service = new ScanJobService(
                org.mockito.Mockito.mock(io.tidecheck.feature.scheduling.application.WorkerIdentity.class),
                null,
                java.time.Duration.ofHours(2),
                new io.tidecheck.datasource.SqliteBusyRetry(1, java.time.Duration.ZERO,
                        java.time.Duration.ZERO, millis -> {
                        }),
                new ScanJobService.NewTransaction() {
                    @Override
                    public <T> T call(java.util.function.Supplier<T> work) {
                        return work.get();
                    }
                },
                runs);
        ScanJobService spied = org.mockito.Mockito.spy(service);
        UUID previous = UUID.randomUUID();
        ScanJob job = new ScanJob();
        org.mockito.Mockito.doReturn(new ScanJobService.Enqueued(job, List.of(previous)))
                .when(spied).enqueueInTransaction(IMAGE_ID, List.of("trivy"), "user", null);
        ScanRunRegistry.Registration registration = runs.register(previous);

        spied.enqueue(IMAGE_ID, List.of("trivy"), "user", null);

        assertTrue(registration.isCancelled());
        Thread.interrupted();
        registration.close();
    }

    private static ScanJob job(ScanJob.Status status) {
        ScanJob job = new ScanJob();
        job.status = status;
        return job;
    }
}
