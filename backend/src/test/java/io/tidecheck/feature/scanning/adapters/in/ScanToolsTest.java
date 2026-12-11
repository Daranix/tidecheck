package io.tidecheck.feature.scanning.adapters.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.application.ImageInventory;
import io.tidecheck.feature.scanning.application.ScanHealth;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.triage.domain.ScanComparison;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScanToolsTest {

    private static JobView jobView(UUID id) {
        return new JobView(
                id, UUID.randomUUID(), "registry.example/app:1.0", null,
                ScanJob.Status.COMPLETED, false, List.of("trivy"), "user", null,
                Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-01-01T10:00:05Z"),
                Instant.parse("2026-01-01T10:01:00Z"));
    }

    @Test
    void requireJobRejectsABlankId() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> ScanTools.requireJob("  ", "jobA"));

        assertEquals("jobA is required", error.getMessage());
    }

    @Test
    void requireJobRejectsAMalformedId() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> ScanTools.requireJob("not-a-uuid", "jobB"));

        assertTrue(error.getMessage().startsWith("jobB is not a valid UUID"));
    }

    @Test
    void comparisonPayloadKeepsCountsAndClassifiedEntries() {
        ScanComparison comparison = new ScanComparison(
                List.of(new ScanComparison.Entry("CVE-1", "openssl", "3.0.1", Finding.Severity.HIGH)),
                List.of(),
                List.of(new ScanComparison.Entry("CVE-2", "curl", null, Finding.Severity.LOW)));

        Map<String, Object> result = ScanTools.comparisonPayload(
                jobView(UUID.randomUUID()), jobView(UUID.randomUUID()), comparison);

        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertEquals(1, summary.get("new"));
        assertEquals(0, summary.get("fixed"));
        assertEquals(1, summary.get("persistent"));
        assertEquals(1, ((List<?>) result.get("new")).size());
        assertTrue(((List<?>) result.get("fixed")).isEmpty());
    }

    @Test
    void healthPayloadCarriesTheThreeSections() {
        ScanHealth health = new ScanHealth(
                List.of(new ScanHealth.StuckJob(
                        UUID.randomUUID(), UUID.randomUUID(), "app:1.0", "node-a", Instant.now())),
                List.of(),
                List.of(new ScanHealth.ScannerFailure("grype", 2, Instant.now())));

        Map<String, Object> result = ScanTools.healthPayload(health);

        assertEquals(1, ((List<?>) result.get("stuckRunningJobs")).size());
        assertTrue(((List<?>) result.get("persistenceFailures")).isEmpty());
        assertEquals(1, ((List<?>) result.get("failingScanners")).size());
    }

    @Test
    void inventoryPayloadMarksAvailabilityAndCountsPackages() {
        UUID jobId = UUID.randomUUID();
        ImageInventory available = new ImageInventory(
                UUID.randomUUID(), "app:1.0", true, null, jobId,
                Instant.parse("2026-01-01T10:00:00Z"),
                List.of(new ImageInventory.Package("zlib", "1.3", "apk")));

        Map<String, Object> packed = ScanTools.inventoryPayload(available);

        assertEquals(true, packed.get("available"));
        assertEquals(1, packed.get("packageCount"));
        assertEquals(jobId, packed.get("scanJobId"));
        assertFalse(packed.containsKey("reason"));

        ImageInventory unavailable = new ImageInventory(
                UUID.randomUUID(), "app:1.0", false, "No syft SBOM data is stored for this image.",
                null, null, List.of());

        Map<String, Object> empty = ScanTools.inventoryPayload(unavailable);

        assertEquals(false, empty.get("available"));
        assertEquals(0, empty.get("packageCount"));
        assertEquals("No syft SBOM data is stored for this image.", empty.get("reason"));
        assertTrue(((List<?>) empty.get("packages")).isEmpty());
    }

    @Test
    void statusPayloadKeepsTheJobsAndReportsTheRealTotal() {
        JobView first = jobView(UUID.randomUUID());
        JobView second = jobView(UUID.randomUUID());

        Map<String, Object> capped = ScanTools.statusPayload(List.of(first, second), 5);

        assertEquals(2, ((List<?>) capped.get("jobs")).size());
        assertEquals(5L, capped.get("total"));
        assertEquals(true, capped.get("hasMore"));

        Map<String, Object> complete = ScanTools.statusPayload(List.of(first, second), 2);

        assertEquals(2L, complete.get("total"));
        assertEquals(false, complete.get("hasMore"));
    }

    @Test
    void requireUuidRejectsBlankAndMalformedIds() {
        assertEquals("imageId is required", assertThrows(
                IllegalArgumentException.class, () -> ScanTools.requireUuid("  ", "imageId")).getMessage());
        assertTrue(assertThrows(
                IllegalArgumentException.class, () -> ScanTools.requireUuid("not-a-uuid", "imageId"))
                .getMessage().startsWith("imageId is not a valid UUID"));
    }
}
