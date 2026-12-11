package io.tidecheck.feature.triage.adapters.out;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingDescriptionSource;
import io.tidecheck.feature.triage.domain.FindingView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PanacheFindingRepositoryTest {

    private static Finding finding(String scanner, String vulnId) {
        Finding finding = new Finding();
        finding.id = UUID.randomUUID();
        finding.scanJobId = UUID.randomUUID();
        finding.scanner = scanner;
        finding.vulnId = vulnId;
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.1";
        finding.ignored = true;
        finding.note = "accepted risk";
        finding.createdAt = Instant.parse("2026-11-18T10:00:00Z");
        return finding;
    }

    @Test
    void resolvesTheOwnScannerDetailAndEverySourceSorted() {
        Finding finding = finding("trivy", "CVE-2026-0001");
        Map<String, List<FindingDescriptionSource>> descriptions = Map.of(
                "CVE-2026-0001",
                List.of(
                        new FindingDescriptionSource("trivy", "trivy text"),
                        new FindingDescriptionSource("grype", "grype text")));

        FindingView view = PanacheFindingRepository.toView(finding, descriptions);

        assertEquals("trivy text", view.detail());
        assertEquals(List.of("grype", "trivy"), view.sources().stream()
                .map(FindingDescriptionSource::scanner)
                .toList());
        assertTrue(view.ignored());
        assertEquals("accepted risk", view.note());
        assertEquals(finding.id, view.id());
    }

    @Test
    void leavesTheDetailNullWhenTheScannerHasNoDescription() {
        Finding finding = finding("syft", "CVE-2026-0001");

        FindingView view = PanacheFindingRepository.toView(
                finding, Map.of("CVE-2026-0001", List.of(new FindingDescriptionSource("trivy", "text"))));

        assertNull(view.detail());
        assertEquals(1, view.sources().size());
    }

    @Test
    void treatsANullScannerDescriptionAsMissing() {
        Finding finding = finding("trivy", "CVE-2026-0001");

        FindingView view = PanacheFindingRepository.toView(
                finding,
                Map.of("CVE-2026-0001", List.of(
                        new FindingDescriptionSource("trivy", null),
                        new FindingDescriptionSource("grype", "grype text"))));

        assertNull(view.detail());
        assertEquals(2, view.sources().size());
    }

    @Test
    void carriesTheFixedVersionReportedByTheScanner() {
        Finding finding = finding("trivy", "CVE-2026-0001");
        finding.fixedVersion = "3.0.2";

        FindingView view = PanacheFindingRepository.toView(finding, Map.of());

        assertEquals("3.0.2", view.fixedVersion());
    }

    @Test
    void handlesVulnerabilitiesWithoutCatalogEntries() {
        FindingView view = PanacheFindingRepository.toView(finding("trivy", "CVE-2026-9"), Map.of());

        assertNull(view.detail());
        assertEquals(List.of(), view.sources());
    }
}
