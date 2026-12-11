package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.ScanJob;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScanHealthTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final Duration TIMEOUT = Duration.ofHours(2);
    private static final UUID IMAGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final ObjectMapper mapper = new ObjectMapper();

    private static ScanJob job(ScanJob.Status status, Instant startedAt) {
        ScanJob job = new ScanJob();
        job.id = UUID.randomUUID();
        job.imageId = IMAGE_ID;
        job.status = status;
        job.startedAt = startedAt;
        job.createdAt = NOW.minus(Duration.ofDays(1));
        return job;
    }

    private JsonNode artifacts(String json) throws Exception {
        return mapper.readTree(json);
    }

    @Test
    void reportsRunningJobOlderThanTheStaleTimeout() {
        ScanJob stuck = job(ScanJob.Status.RUNNING, NOW.minus(TIMEOUT).minusSeconds(1));

        ScanHealth health = ScanHealth.of(
                List.of(stuck), List.of(), Map.of(), Map.of(), NOW, TIMEOUT);

        assertEquals(1, health.stuckJobs().size());
        assertEquals(stuck.id, health.stuckJobs().getFirst().jobId());
    }

    @Test
    void keepsRunningJobWithinTheStaleTimeout() {
        ScanJob fresh = job(ScanJob.Status.RUNNING, NOW.minus(TIMEOUT).plusSeconds(1));

        ScanHealth health = ScanHealth.of(
                List.of(fresh), List.of(), Map.of(), Map.of(), NOW, TIMEOUT);

        assertTrue(health.stuckJobs().isEmpty());
    }

    @Test
    void nonPositiveTimeoutDisablesStuckDetection() {
        ScanJob old = job(ScanJob.Status.RUNNING, NOW.minus(Duration.ofDays(1)));

        ScanHealth health = ScanHealth.of(
                List.of(old), List.of(), Map.of(), Map.of(), NOW, Duration.ZERO);

        assertTrue(health.stuckJobs().isEmpty());
    }

    @Test
    void reportsFailedJobWithAPersistenceError() {
        ScanJob failed = job(ScanJob.Status.FAILED, NOW.minusSeconds(30));
        failed.errorMessage = "unable to persist 12 finding(s): database is locked";
        failed.finishedAt = NOW;

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(failed), Map.of(), Map.of(), NOW, TIMEOUT);

        assertEquals(1, health.persistenceFailures().size());
        assertEquals(failed.id, health.persistenceFailures().getFirst().jobId());
    }

    @Test
    void scannerErrorIsNotAPersistenceError() {
        ScanJob failed = job(ScanJob.Status.FAILED, NOW.minusSeconds(30));
        failed.errorMessage = "trivy: exit code 1";

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(failed), Map.of(), Map.of(), NOW, TIMEOUT);

        assertTrue(health.persistenceFailures().isEmpty());
    }

    @Test
    void countsScannersThatFailedRecently() throws Exception {
        ScanJob job = job(ScanJob.Status.COMPLETED, NOW.minusSeconds(60));
        job.scanners = new String[] {"trivy", "grype"};
        job.finishedAt = NOW;
        JsonNode raw = artifacts(
                "{\"trivy\":{\"Results\":[]},\"grype\":{\"error\":\"grype failed\"}}");

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(job), Map.of(),
                Map.of(job.id, raw), NOW, TIMEOUT);

        assertEquals(1, health.failingScanners().size());
        assertEquals("grype", health.failingScanners().getFirst().scanner());
        assertEquals(1, health.failingScanners().getFirst().failedCount());
    }

    @Test
    void persistenceFailureWithoutArtifactsDoesNotCountScannersAsFailed() {
        ScanJob failed = job(ScanJob.Status.FAILED, NOW.minusSeconds(30));
        failed.scanners = new String[] {"trivy", "grype"};
        failed.errorMessage = "unable to persist 3 finding(s): SQLITE_BUSY";

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(failed), Map.of(), Map.of(), NOW, TIMEOUT);

        assertEquals(1, health.persistenceFailures().size());
        assertTrue(health.failingScanners().isEmpty());
    }

    @Test
    void aggregatesRepeatedScannerFailuresAndOrdersByCount() throws Exception {
        ScanJob first = job(ScanJob.Status.COMPLETED, NOW.minusSeconds(120));
        first.scanners = new String[] {"grype"};
        first.finishedAt = NOW.minusSeconds(100);
        ScanJob second = job(ScanJob.Status.COMPLETED, NOW.minusSeconds(60));
        second.scanners = new String[] {"grype"};
        second.finishedAt = NOW;

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(first, second), Map.of(),
                Map.of(
                        first.id, artifacts("{\"grype\":{\"error\":\"failed\"}}"),
                        second.id, artifacts("{\"grype\":{\"error\":\"failed\"}}")),
                NOW, TIMEOUT);

        assertEquals(1, health.failingScanners().size());
        assertEquals(2, health.failingScanners().getFirst().failedCount());
        assertEquals(NOW, health.failingScanners().getFirst().lastFailedAt());
    }

    @Test
    void truncatesLongPersistenceErrorWithAnExplicitMarker() {
        ScanJob failed = job(ScanJob.Status.FAILED, NOW.minusSeconds(30));
        failed.errorMessage = "unable to persist 3 finding(s): " + "x".repeat(1_000);
        failed.finishedAt = NOW;

        ScanHealth health = ScanHealth.of(
                List.of(), List.of(failed), Map.of(), Map.of(), NOW, TIMEOUT);

        String message = health.persistenceFailures().getFirst().errorMessage();
        assertEquals(ScanHealth.MAX_MESSAGE_LENGTH, message.length());
        assertTrue(message.endsWith(ScanDiagnostics.TRUNCATION_MARK), message);
        assertTrue(message.contains("truncated"), message);
    }

    @Test
    void persistenceErrorDetectionIsCaseInsensitive() {
        assertTrue(ScanHealth.isPersistenceError("UNable to PERSIST 3 finding(s)"));
        assertTrue(ScanHealth.isPersistenceError("SQLITE_BUSY"));
        assertTrue(ScanHealth.isPersistenceError("database is locked"));
        assertFalse(ScanHealth.isPersistenceError("trivy: exit code 1"));
        assertFalse(ScanHealth.isPersistenceError(null));
        assertFalse(ScanHealth.isPersistenceError("  "));
    }
}
