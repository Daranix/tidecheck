package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScanComparisonTest {

    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");

    private static FindingView view(
            String vulnId, String component, String version, Finding.Severity severity) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", vulnId, severity,
                component, version, null, "detail", List.of(), false, null, NOW);
    }

    private static FindingView view(String vulnId, String component, String version) {
        return view(vulnId, component, version, Finding.Severity.HIGH);
    }

    @Test
    void findingOnlyInCandidateIsNew() {
        ScanComparison comparison = ScanComparison.of(
                List.of(),
                List.of(view("CVE-1", "openssl", "3.0.1")));

        assertEquals(1, comparison.newFindings().size());
        assertEquals("CVE-1", comparison.newFindings().getFirst().vulnId());
        assertTrue(comparison.fixedFindings().isEmpty());
        assertTrue(comparison.persistentFindings().isEmpty());
    }

    @Test
    void findingOnlyInBaselineIsFixed() {
        ScanComparison comparison = ScanComparison.of(
                List.of(view("CVE-1", "openssl", "3.0.1")),
                List.of());

        assertEquals(1, comparison.fixedFindings().size());
        assertEquals("CVE-1", comparison.fixedFindings().getFirst().vulnId());
        assertTrue(comparison.newFindings().isEmpty());
        assertTrue(comparison.persistentFindings().isEmpty());
    }

    @Test
    void findingInBothJobsIsPersistent() {
        ScanComparison comparison = ScanComparison.of(
                List.of(view("CVE-1", "openssl", "3.0.1")),
                List.of(view("CVE-1", "openssl", "3.0.1")));

        assertEquals(1, comparison.persistentFindings().size());
        assertTrue(comparison.newFindings().isEmpty());
        assertTrue(comparison.fixedFindings().isEmpty());
    }

    @Test
    void matchesWithoutVersionWhenTheScannerReportedNone() {
        ScanComparison comparison = ScanComparison.of(
                List.of(view("CVE-1", "openssl", null)),
                List.of(view("CVE-1", "openssl", null)));

        assertEquals(1, comparison.persistentFindings().size());
        assertEquals(null, comparison.persistentFindings().getFirst().version());
    }

    @Test
    void differentInstalledVersionsAreNotTheSameFinding() {
        ScanComparison comparison = ScanComparison.of(
                List.of(view("CVE-1", "openssl", "1.0")),
                List.of(view("CVE-1", "openssl", "2.0")));

        assertEquals(1, comparison.fixedFindings().size());
        assertEquals(1, comparison.newFindings().size());
        assertTrue(comparison.persistentFindings().isEmpty());
    }

    @Test
    void duplicateScannerRowsCollapseToOneIdentity() {
        ScanComparison comparison = ScanComparison.of(
                List.of(view("CVE-1", "openssl", "3.0.1")),
                List.of(
                        view("CVE-1", "openssl", "3.0.1", Finding.Severity.MEDIUM),
                        view("CVE-1", "openssl", "3.0.1", Finding.Severity.CRITICAL)));

        assertEquals(1, comparison.persistentFindings().size());
        assertEquals(
                Finding.Severity.CRITICAL,
                comparison.persistentFindings().getFirst().severity());
    }

    @Test
    void emptyInputsProduceEmptyClassification() {
        ScanComparison comparison = ScanComparison.of(List.of(), List.of());

        assertTrue(comparison.newFindings().isEmpty());
        assertTrue(comparison.fixedFindings().isEmpty());
        assertTrue(comparison.persistentFindings().isEmpty());
    }
}
