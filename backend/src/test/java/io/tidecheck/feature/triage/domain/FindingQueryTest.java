package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingQueryTest {

    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");

    private static FindingView view(Finding.Severity severity, String vulnId, Instant createdAt) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", vulnId, severity,
                "openssl", "3.0.1", "detail", List.of(), false, null, createdAt);
    }

    private static FindingQuery query(
            Set<Finding.Severity> severities, String vulnId, Instant after, Instant before) {
        return new FindingQuery(severities, vulnId, after, before);
    }

    @Test
    void anEmptyQueryMatchesEveryFinding() {
        FindingQuery query = FindingQuery.none();

        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-2026-0001", NOW)));
        assertTrue(query.matches(view(null, null, null)));
    }

    @Test
    void multipleSeveritiesMatchAnyOfThem() {
        FindingQuery query = query(Set.of(Finding.Severity.CRITICAL, Finding.Severity.HIGH), null, null, null);

        assertTrue(query.matches(view(Finding.Severity.CRITICAL, "CVE-1", NOW)));
        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-2", NOW)));
        assertFalse(query.matches(view(Finding.Severity.LOW, "CVE-3", NOW)));
    }

    @Test
    void aSeverityFilterExcludesFindingsWithoutSeverity() {
        FindingQuery query = query(Set.of(Finding.Severity.HIGH), null, null, null);

        assertFalse(query.matches(view(null, "CVE-1", NOW)));
    }

    @Test
    void exactVulnIdIsNotASubstringMatch() {
        FindingQuery query = query(Set.of(), "CVE-2026-0001", null, null);

        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-2026-0001", NOW)));
        assertFalse(query.matches(view(Finding.Severity.HIGH, "CVE-2026-00011", NOW)));
        assertFalse(query.matches(view(Finding.Severity.HIGH, "prefix-CVE-2026-0001", NOW)));
    }

    @Test
    void vulnIdMatchIgnoresCaseAndSurroundingWhitespace() {
        FindingQuery query = query(Set.of(), "  cve-2026-0001 ", null, null);

        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-2026-0001", NOW)));
    }

    @Test
    void dateRangeIsInclusiveAtBothBounds() {
        Instant after = NOW.minusSeconds(60);
        Instant before = NOW.plusSeconds(60);
        FindingQuery query = query(Set.of(), null, after, before);

        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-1", after)));
        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-2", before)));
        assertTrue(query.matches(view(Finding.Severity.HIGH, "CVE-3", NOW)));
        assertFalse(query.matches(view(Finding.Severity.HIGH, "CVE-4", after.minusSeconds(1))));
        assertFalse(query.matches(view(Finding.Severity.HIGH, "CVE-5", before.plusSeconds(1))));
    }

    @Test
    void dateRangeExcludesFindingsWithoutCreatedAt() {
        FindingQuery query = query(Set.of(), null, NOW.minusSeconds(60), NOW.plusSeconds(60));

        assertFalse(query.matches(view(Finding.Severity.HIGH, "CVE-1", null)));
    }

    @Test
    void everyFilterAppliesTogether() {
        FindingQuery query = query(
                Set.of(Finding.Severity.HIGH), "CVE-2026-0001", NOW.minusSeconds(60), NOW.plusSeconds(60));

        List<FindingView> kept = query.apply(List.of(
                view(Finding.Severity.HIGH, "CVE-2026-0001", NOW),
                view(Finding.Severity.LOW, "CVE-2026-0001", NOW),
                view(Finding.Severity.HIGH, "CVE-2026-0002", NOW),
                view(Finding.Severity.HIGH, "CVE-2026-0001", NOW.minusSeconds(120))));

        assertEquals(1, kept.size());
        assertEquals("CVE-2026-0001", kept.get(0).vulnId());
        assertEquals(Finding.Severity.HIGH, kept.get(0).severity());
    }
}
