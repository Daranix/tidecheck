package io.tidecheck.feature.scanning.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes.Entry;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScannerOutcomesTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void failedScannerIsFailedEvenWhenTheJobCompleted() throws Exception {
        JsonNode artifacts = mapper.readTree(
                "{\"trivy\":{\"Results\":[]},\"grype\":{\"error\":\"grype failed with exit code 1\"}}");

        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"trivy", "grype"}, ScanJob.Status.COMPLETED, artifacts);

        assertEquals(new Entry("trivy", ScanJob.Status.COMPLETED), entries.get(0));
        assertEquals(new Entry("grype", ScanJob.Status.FAILED), entries.get(1));
    }

    @Test
    void successfulScannerWithoutErrorIsCompleted() throws Exception {
        JsonNode artifacts = mapper.readTree("{\"trivy\":{\"Results\":[]}}");

        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"trivy"}, ScanJob.Status.COMPLETED, artifacts);

        assertEquals(new Entry("trivy", ScanJob.Status.COMPLETED), entries.getFirst());
    }

    @Test
    void unknownScannerErrorArtifactIsFailed() throws Exception {
        JsonNode artifacts = mapper.readTree("{\"missing\":{\"error\":\"unknown scanner\"}}");

        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"missing"}, ScanJob.Status.COMPLETED, artifacts);

        assertEquals(new Entry("missing", ScanJob.Status.FAILED), entries.getFirst());
    }

    @Test
    void runningJobReportsRunningForEveryScanner() {
        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"trivy", "grype"}, ScanJob.Status.RUNNING, null);

        assertEquals(List.of(
                new Entry("trivy", ScanJob.Status.RUNNING),
                new Entry("grype", ScanJob.Status.RUNNING)), entries);
    }

    @Test
    void failedJobWithoutArtifactsReportsFailedForEveryScanner() {
        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"trivy"}, ScanJob.Status.FAILED, null);

        assertEquals(new Entry("trivy", ScanJob.Status.FAILED), entries.getFirst());
    }

    @Test
    void nullAndBlankScannersAreIgnored() {
        List<Entry> entries = ScannerOutcomes.from(
                new String[] {"trivy", null, "  "}, ScanJob.Status.COMPLETED, null);

        assertEquals(1, entries.size());
        assertEquals("trivy", entries.getFirst().scanner());
    }

    @Test
    void noScannersProducesNoEntries() {
        assertTrue(ScannerOutcomes.from(null, ScanJob.Status.COMPLETED, null).isEmpty());
    }
}
