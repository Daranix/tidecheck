package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.ScanJob;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Multi-node recovery rule: a node only fails jobs it owned itself (restart) or jobs whose
 * owner stopped checking in. A live peer's running scan must never be marked failed.
 */
class StaleJobRecoveryTest {

    private static final Set<String> LIVE_NODES = Set.of("node-a", "node-b");

    @Test
    void recoversJobsWithoutRecordedOwner() {
        assertTrue(ScanJobService.isRecoverable(null, "node-b", LIVE_NODES));
        assertTrue(ScanJobService.isRecoverable("  ", "node-b", LIVE_NODES));
    }

    @Test
    void recoversJobsOwnedByThisNode() {
        assertTrue(ScanJobService.isRecoverable("node-b", "node-b", LIVE_NODES));
    }

    @Test
    void keepsJobsOwnedByLivePeers() {
        assertFalse(ScanJobService.isRecoverable("node-a", "node-b", LIVE_NODES));
    }

    @Test
    void recoversJobsOwnedByDeadPeers() {
        assertTrue(ScanJobService.isRecoverable("node-a", "node-b", Set.of("node-b")));
    }

    @Test
    void periodicSweepIgnoresJobsOwnedByThisNode() {
        assertFalse(ScanJobService.isAbandoned("node-b", "node-b", Set.of("node-b")));
        assertFalse(ScanJobService.isAbandoned("node-b", "node-b", Set.of()));
    }

    @Test
    void periodicSweepIgnoresJobsWithoutOwner() {
        assertFalse(ScanJobService.isAbandoned(null, "node-b", Set.of("node-b")));
        assertFalse(ScanJobService.isAbandoned("  ", "node-b", Set.of("node-b")));
    }

    @Test
    void periodicSweepKeepsLivePeersWork() {
        assertFalse(ScanJobService.isAbandoned("node-a", "node-b", LIVE_NODES));
    }

    @Test
    void periodicSweepRecoversDeadPeersWork() {
        assertTrue(ScanJobService.isAbandoned("node-a", "node-b", Set.of("node-b")));
        assertTrue(ScanJobService.isAbandoned("node-a", "node-b", null));
    }

    private static final Duration TIMEOUT = Duration.ofHours(2);
    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void runningJobPastTheStaleTimeoutIsRecoverable() {
        ScanJob job = runningJob(NOW.minus(TIMEOUT).minusSeconds(1));
        assertTrue(ScanJobService.isTimedOut(job, NOW, TIMEOUT));
    }

    @Test
    void runningJobWithinTheStaleTimeoutIsKept() {
        ScanJob job = runningJob(NOW.minus(TIMEOUT).plusSeconds(1));
        assertFalse(ScanJobService.isTimedOut(job, NOW, TIMEOUT));
    }

    @Test
    void staleTimeoutFallsBackToCreationTime() {
        ScanJob job = runningJob(null);
        job.createdAt = NOW.minus(TIMEOUT).minusSeconds(1);
        assertTrue(ScanJobService.isTimedOut(job, NOW, TIMEOUT));
    }

    @Test
    void nonPositiveTimeoutDisablesTimeoutRecovery() {
        ScanJob job = runningJob(NOW.minus(Duration.ofDays(1)));
        assertFalse(ScanJobService.isTimedOut(job, NOW, Duration.ZERO));
        assertFalse(ScanJobService.isTimedOut(job, NOW, null));
    }

    @Test
    void timeoutDiagnosticNoteNamesTheTimeout() {
        String note = ScanJobService.timedOutNote(TIMEOUT);
        assertTrue(note.contains("stale"), note);
        assertTrue(note.contains("PT2H"), note);
    }

    private static ScanJob runningJob(Instant startedAt) {
        ScanJob job = new ScanJob();
        job.status = ScanJob.Status.RUNNING;
        job.startedAt = startedAt;
        job.createdAt = NOW.minus(Duration.ofDays(1));
        return job;
    }
}
