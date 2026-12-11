package io.tidecheck.feature.triage.adapters.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingQuery;
import io.tidecheck.feature.triage.domain.FindingView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingToolsTest {

    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");

    private static FindingView view(Finding.Severity severity, String vulnId, Instant createdAt) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", vulnId, severity,
                "openssl", "3.0.1", "detail", List.of(), false, null, createdAt);
    }

    private static List<FindingView> fixture() {
        return List.of(
                view(Finding.Severity.MEDIUM, "CVE-1", NOW),
                view(Finding.Severity.CRITICAL, "CVE-2", NOW),
                view(Finding.Severity.HIGH, "CVE-3", NOW),
                view(Finding.Severity.HIGH, "CVE-4", NOW));
    }

    @SuppressWarnings("unchecked")
    private static List<FindingView> findings(Map<String, Object> result) {
        return (List<FindingView>) result.get("findings");
    }

    @Test
    void summaryKeepsTheDeclaredTotalWhilePaging() {
        Map<String, Object> result = FindingTools.summarize(
                fixture(), FindingQuery.none(), 0, 2);

        assertEquals(4, result.get("total"));
        assertEquals(2, result.get("returned"));
        assertEquals(0, result.get("offset"));
        assertEquals(2, result.get("limit"));
        assertEquals(2, findings(result).size());
    }

    @Test
    void secondPageIsDisjointFromTheFirstAndKeepsTheTotal() {
        List<FindingView> all = fixture();

        Map<String, Object> first = FindingTools.summarize(all, FindingQuery.none(), 0, 2);
        Map<String, Object> second = FindingTools.summarize(all, FindingQuery.none(), 2, 2);

        assertEquals(4, second.get("total"));
        assertTrue(findings(first).stream().noneMatch(findings(second)::contains));
    }

    @Test
    void bySeverityCountsTheWholeFilteredSetNotJustThePage() {
        Map<String, Object> result = FindingTools.summarize(
                fixture(), new FindingQuery(Set.of(Finding.Severity.HIGH), null, null, null), 0, 1);

        assertEquals(2, result.get("total"));
        assertEquals(1, findings(result).size());
        @SuppressWarnings("unchecked")
        Map<String, Long> bySeverity = (Map<String, Long>) result.get("bySeverity");
        assertEquals(Map.of("HIGH", 2L), bySeverity);
    }

    @Test
    void orderingBySeverityThenIdIsPreserved() {
        List<FindingView> all = fixture();

        Map<String, Object> result = FindingTools.summarize(all, FindingQuery.none(), 0, 10);

        assertEquals(
                List.of(Finding.Severity.CRITICAL, Finding.Severity.HIGH,
                        Finding.Severity.HIGH, Finding.Severity.MEDIUM),
                findings(result).stream().map(FindingView::severity).toList());
    }
}
