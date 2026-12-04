package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import io.tidecheck.feature.scanning.domain.ScanReport;
import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.feature.scanning.adapters.out.ScannerRegistry;
import io.tidecheck.feature.scanning.domain.Severity;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ScanExecutorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private ScannerRegistry registry;
    private ScanJobService jobService;
    private FindingService findingService;
    private ImageService imageService;
    private ScanExecutor executor;

    @BeforeEach
    void setUp() {
        registry = mock(ScannerRegistry.class);
        jobService = mock(ScanJobService.class);
        findingService = mock(FindingService.class);
        imageService = mock(ImageService.class);
        executor = new ScanExecutor(
                registry,
                jobService,
                findingService,
                imageService,
                mock(ScanLogService.class),
                mapper,
                mock(io.tidecheck.crypto.CredentialCipher.class));
    }

    @Test
    void partialFailureKeepsSuccessfulFindingsAndRecordsWarning() throws Exception {
        when(imageService.findEntity(7L)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy", "grype"))), List.of());
        when(registry.get("trivy")).thenReturn(Optional.of(successfulScanner()));
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype")));

        assertEquals(1, executor.processQueuedJobs());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NormalizedFinding>> findings = ArgumentCaptor.forClass(List.class);
        verify(findingService).persist(eq(42L), findings.capture());
        assertEquals(1, findings.getValue().size());
        assertEquals("CVE-1", findings.getValue().getFirst().vulnId());

        ArgumentCaptor<byte[]> raw = ArgumentCaptor.forClass(byte[].class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(42L), raw.capture(), eq(true), warnings.capture());
        JsonNode artifacts = mapper.readTree(raw.getValue());
        assertTrue(artifacts.has("trivy"));
        assertTrue(artifacts.get("grype").get("error").asText().contains("boom"));
        assertTrue(warnings.getValue().stream().anyMatch(warning -> warning.contains("boom")));
    }

    @Test
    void allScannersFailingMarksJobFailed() {
        when(imageService.findEntity(7L)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("grype"))), List.of());
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype")));

        executor.processQueuedJobs();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(42L), org.mockito.ArgumentMatchers.any(byte[].class), eq(false),
                warnings.capture());
        assertTrue(warnings.getValue().stream().anyMatch(warning -> warning.contains("grype")));
    }

    @Test
    void failureDiagnosticsAreSanitizedAndCapped() throws Exception {
        when(imageService.findEntity(7L)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("grype"))), List.of());
        String noisy = "\u001B[31m" + "x".repeat(2_000) + "\u001B[0m";
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype", noisy)));

        executor.processQueuedJobs();

        ArgumentCaptor<byte[]> raw = ArgumentCaptor.forClass(byte[].class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(42L), raw.capture(), eq(false), warnings.capture());

        String diagnostic = warnings.getValue().getFirst();
        assertTrue(diagnostic.startsWith("grype: "));
        assertFalse(diagnostic.contains("\u001B"));
        assertTrue(diagnostic.length() <= ScanDiagnostics.MAX_CAUSE_LENGTH);
        assertTrue(diagnostic.endsWith("…"));

        JsonNode artifacts = mapper.readTree(raw.getValue());
        assertEquals(diagnostic, artifacts.get("grype").get("error").asText());
    }

    @Test
    void unknownScannerIsRecordedWithoutAbortingTheJob() {
        when(imageService.findEntity(7L)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("missing"))), List.of());
        when(registry.get("missing")).thenReturn(Optional.empty());

        executor.processQueuedJobs();

        verify(jobService).finish(eq(42L), org.mockito.ArgumentMatchers.any(byte[].class), eq(false),
                org.mockito.ArgumentMatchers.anyList());
        verify(findingService).persist(eq(42L), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void missingImageFailsWithoutPersistingFindings() {
        when(imageService.findEntity(7L)).thenReturn(Optional.empty());
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy"))), List.of());

        executor.processQueuedJobs();

        verify(findingService, never()).persist(eq(42L), anyList());
        verify(jobService).finish(eq(42L), org.mockito.ArgumentMatchers.any(byte[].class), eq(false),
                eq(List.of("image not found")));
    }

    @Test
    void noQueuedJobsDoesNothing() {
        when(jobService.claimQueued(5)).thenReturn(List.of());

        assertEquals(0, executor.processQueuedJobs());

        verify(findingService, never()).persist(org.mockito.ArgumentMatchers.anyLong(), anyList());
        verify(imageService, never()).findEntity(org.mockito.ArgumentMatchers.anyLong());
    }

    private static ScanJob job(List<String> scanners) {
        ScanJob job = new ScanJob();
        job.id = 42L;
        job.imageId = 7L;
        job.scanners = scanners.toArray(String[]::new);
        return job;
    }

    private static Image image() {
        Image image = new Image();
        image.id = 7L;
        image.reference = "registry/app:1";
        image.architecture = "amd64";
        return image;
    }

    private static Scanner successfulScanner() {
        NormalizedFinding finding = new NormalizedFinding(
                "trivy", "CVE-1", Severity.HIGH, "openssl", "1.0", "issue");
        ScanReport report = new ScanReport(
                "trivy", "{\"Results\":[]}".getBytes(StandardCharsets.UTF_8), List.of(finding), List.of());
        return scanner("trivy", report);
    }

    private static Scanner failingScanner(String name) {
        return failingScanner(name, "boom");
    }

    private static Scanner failingScanner(String name, String message) {
        return new Scanner() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public ScanReport scan(ScanTarget target) {
                throw new IllegalStateException(message);
            }
        };
    }

    private static Scanner scanner(String name, ScanReport report) {
        return new Scanner() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public ScanReport scan(ScanTarget target) {
                return report;
            }
        };
    }
}
