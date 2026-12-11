package io.tidecheck.feature.scanning.application;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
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
import io.tidecheck.feature.scanning.domain.ScanOutcome;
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

    private static final UUID JOB_ID = UUID.randomUUID();
    private static final UUID IMAGE_ID = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper();
    private ScannerRegistry registry;
    private ScanJobService jobService;
    private FindingsWriter findingsWriter;
    private ImageService imageService;
    private ScanLogService logService;
    private ScanSettingsService scanSettings;
    private ScanExecutor executor;

    @BeforeEach
    void setUp() {
        registry = mock(ScannerRegistry.class);
        jobService = mock(ScanJobService.class);
        findingsWriter = mock(FindingsWriter.class);
        imageService = mock(ImageService.class);
        logService = mock(ScanLogService.class);
        scanSettings = mock(ScanSettingsService.class);
        when(scanSettings.effectiveConcurrency()).thenReturn(5);
        executor = new ScanExecutor(
                registry,
                jobService,
                findingsWriter,
                imageService,
                logService,
                mapper,
                mock(io.tidecheck.crypto.CredentialCipher.class),
                scanSettings);
    }

    @Test
    void partialFailureKeepsSuccessfulFindingsAndRecordsWarning() throws Exception {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy", "grype"))), List.of());
        when(registry.get("trivy")).thenReturn(Optional.of(successfulScanner()));
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype")));

        assertEquals(1, executor.processQueuedJobs());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NormalizedFinding>> findings = ArgumentCaptor.forClass(List.class);
        verify(findingsWriter).persist(eq(JOB_ID), findings.capture());
        assertEquals(1, findings.getValue().size());
        assertEquals("CVE-1", findings.getValue().getFirst().vulnId());

        ArgumentCaptor<byte[]> raw = ArgumentCaptor.forClass(byte[].class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(JOB_ID), raw.capture(), eq(new ScanOutcome(1, 1)), warnings.capture());
        JsonNode artifacts = mapper.readTree(raw.getValue());
        assertTrue(artifacts.has("trivy"));
        assertTrue(artifacts.get("grype").get("error").asText().contains("boom"));
        assertTrue(warnings.getValue().stream().anyMatch(warning -> warning.contains("boom")));
    }

    @Test
    void allScannersFailingMarksJobFailed() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("grype"))), List.of());
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype")));

        executor.processQueuedJobs();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(JOB_ID), org.mockito.ArgumentMatchers.any(byte[].class),
                eq(new ScanOutcome(0, 1)), warnings.capture());
        assertTrue(warnings.getValue().stream().anyMatch(warning -> warning.contains("grype")));
    }

    @Test
    void failureDiagnosticsAreSanitizedAndCapped() throws Exception {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("grype"))), List.of());
        String noisy = "\u001B[31m" + "x".repeat(2_000) + "\u001B[0m";
        when(registry.get("grype")).thenReturn(Optional.of(failingScanner("grype", noisy)));

        executor.processQueuedJobs();

        ArgumentCaptor<byte[]> raw = ArgumentCaptor.forClass(byte[].class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(JOB_ID), raw.capture(), eq(new ScanOutcome(0, 1)), warnings.capture());

        String diagnostic = warnings.getValue().getFirst();
        assertTrue(diagnostic.startsWith("grype: "));
        assertFalse(diagnostic.contains("\u001B"));
        assertTrue(diagnostic.length() <= ScanDiagnostics.MAX_CAUSE_LENGTH);
        assertTrue(diagnostic.endsWith(ScanDiagnostics.TRUNCATION_MARK));

        JsonNode artifacts = mapper.readTree(raw.getValue());
        assertEquals(diagnostic, artifacts.get("grype").get("error").asText());

        // The full cause stays available in the scan log even though the stored summary is capped.
        ArgumentCaptor<String> logged = ArgumentCaptor.forClass(String.class);
        verify(logService, org.mockito.Mockito.atLeastOnce()).append(eq(JOB_ID), logged.capture());
        assertTrue(logged.getAllValues().stream()
                .anyMatch(line -> line.startsWith("ERROR: grype: ")
                        && line.length() > ScanDiagnostics.MAX_CAUSE_LENGTH));
    }

    @Test
    void unknownScannerIsRecordedWithoutAbortingTheJob() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("missing"))), List.of());
        when(registry.get("missing")).thenReturn(Optional.empty());

        executor.processQueuedJobs();

        verify(jobService).finish(eq(JOB_ID), org.mockito.ArgumentMatchers.any(byte[].class),
                eq(new ScanOutcome(0, 1)), org.mockito.ArgumentMatchers.anyList());
        verify(findingsWriter).persist(eq(JOB_ID), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void missingImageFailsWithoutPersistingFindings() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.empty());
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy"))), List.of());

        executor.processQueuedJobs();

        verify(findingsWriter, never()).persist(eq(JOB_ID), anyList());
        verify(jobService).finish(eq(JOB_ID), org.mockito.ArgumentMatchers.any(byte[].class),
                eq(ScanOutcome.none()), eq(List.of("image not found")));
    }

    @Test
    void allScannersSucceedingLeavesTheJobCompletedWithoutPartial() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy", "grype"))), List.of());
        when(registry.get("trivy")).thenReturn(Optional.of(successfulScanner()));
        when(registry.get("grype")).thenReturn(Optional.of(successfulScanner()));

        executor.processQueuedJobs();

        verify(jobService).finish(eq(JOB_ID), org.mockito.ArgumentMatchers.any(byte[].class),
                eq(new ScanOutcome(2, 0)), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void persistenceFailureMarksJobFailedWithTheScannerResultCount() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy"))), List.of());
        when(registry.get("trivy")).thenReturn(Optional.of(scannerWithFindings("trivy", 2)));
        doThrow(new IllegalStateException("database is locked"))
                .when(findingsWriter).persist(eq(JOB_ID), anyList());

        executor.processQueuedJobs();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> warnings = ArgumentCaptor.forClass(List.class);
        verify(jobService).finish(eq(JOB_ID), any(byte[].class), eq(ScanOutcome.none()), warnings.capture());
        String message = warnings.getValue().getFirst();
        assertTrue(message.contains("2 finding"), message);
        assertTrue(message.contains("database is locked"), message);
    }

    @Test
    void persistenceFailureStillFinishesTheJobWhenErrorLoggingFails() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.of(image()));
        when(jobService.claimQueued(5)).thenReturn(List.of(job(List.of("trivy"))), List.of());
        when(registry.get("trivy")).thenReturn(Optional.of(scannerWithFindings("trivy", 1)));
        doThrow(new IllegalStateException("database is locked"))
                .when(findingsWriter).persist(eq(JOB_ID), anyList());
        doThrow(new IllegalStateException("log disk full"))
                .when(logService).append(eq(JOB_ID), startsWith("ERROR:"));

        executor.processQueuedJobs();

        verify(jobService).finish(eq(JOB_ID), any(byte[].class), eq(ScanOutcome.none()), anyList());
    }

    @Test
    void noQueuedJobsDoesNothing() {
        when(jobService.claimQueued(5)).thenReturn(List.of());

        assertEquals(0, executor.processQueuedJobs());

        verify(findingsWriter, never()).persist(org.mockito.ArgumentMatchers.any(), anyList());
        verify(imageService, never()).findEntity(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void reReadsTheConcurrencySettingOnEverySchedulingCycle() {
        when(imageService.findEntity(IMAGE_ID)).thenReturn(Optional.empty());
        when(scanSettings.effectiveConcurrency()).thenReturn(3, 1);
        when(jobService.claimQueued(3)).thenReturn(List.of(job(List.of("trivy"))));
        when(jobService.claimQueued(1)).thenReturn(List.of());

        assertEquals(1, executor.processQueuedJobs());

        verify(jobService).claimQueued(3);
        verify(jobService).claimQueued(1);
    }

    private static ScanJob job(List<String> scanners) {
        ScanJob job = new ScanJob();
        job.id = JOB_ID;
        job.imageId = IMAGE_ID;
        job.scanners = scanners.toArray(String[]::new);
        return job;
    }

    private static Image image() {
        Image image = new Image();
        image.id = IMAGE_ID;
        image.reference = "registry/app:1";
        image.architecture = "amd64";
        return image;
    }

    private static Scanner successfulScanner() {
        NormalizedFinding finding = new NormalizedFinding(
                "trivy", "CVE-1", Severity.HIGH, "openssl", "1.0", null, "issue");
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

    private static Scanner scannerWithFindings(String name, int count) {
        List<NormalizedFinding> findings = java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> new NormalizedFinding(
                        name, "CVE-" + index, Severity.HIGH, "openssl", "1.0", null, "issue"))
                .toList();
        ScanReport report = new ScanReport(
                name, "{}".getBytes(StandardCharsets.UTF_8), findings, List.of());
        return scanner(name, report);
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
