package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingAggregateTest {

    private static FindingView view(Finding.Severity severity, String component) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", "CVE-2026-0001", severity,
                component, "3.0.1", null, "detail", List.of(), false, null,
                Instant.parse("2026-11-18T10:00:00Z"));
    }

    @Test
    void countsEverySeverityOverTheWholeListAndKeepsTheTotal() {
        FindingAggregate aggregate = FindingAggregate.of(List.of(
                view(Finding.Severity.CRITICAL, "openssl"),
                view(Finding.Severity.HIGH, "openssl"),
                view(Finding.Severity.HIGH, "curl"),
                view(Finding.Severity.LOW, "zlib")), 5);

        assertEquals(4, aggregate.totalItems());
        assertEquals(1, aggregate.bySeverity().get(Finding.Severity.CRITICAL));
        assertEquals(2, aggregate.bySeverity().get(Finding.Severity.HIGH));
        assertEquals(1, aggregate.bySeverity().get(Finding.Severity.LOW));
    }

    @Test
    void ranksComponentsByTotalFindingsAndLimitsTheList() {
        FindingAggregate aggregate = FindingAggregate.of(List.of(
                view(Finding.Severity.HIGH, "curl"),
                view(Finding.Severity.HIGH, "openssl"),
                view(Finding.Severity.CRITICAL, "openssl"),
                view(Finding.Severity.LOW, "zlib")), 2);

        assertEquals(2, aggregate.topComponents().size());
        assertEquals("openssl", aggregate.topComponents().get(0).component());
        assertEquals(2, aggregate.topComponents().get(0).total());
        assertEquals("curl", aggregate.topComponents().get(1).component());
    }

    @Test
    void keepsThePerComponentSeverityBreakdown() {
        FindingAggregate aggregate = FindingAggregate.of(List.of(
                view(Finding.Severity.CRITICAL, "openssl"),
                view(Finding.Severity.HIGH, "openssl"),
                view(Finding.Severity.HIGH, "openssl")), 5);

        FindingAggregate.ComponentCount openssl = aggregate.topComponents().get(0);
        assertEquals(3, openssl.total());
        assertEquals(1, openssl.bySeverity().get(Finding.Severity.CRITICAL));
        assertEquals(2, openssl.bySeverity().get(Finding.Severity.HIGH));
    }

    @Test
    void breaksComponentTiesByName() {
        FindingAggregate aggregate = FindingAggregate.of(List.of(
                view(Finding.Severity.HIGH, "zlib"),
                view(Finding.Severity.HIGH, "curl")), 5);

        assertEquals("curl", aggregate.topComponents().get(0).component());
        assertEquals("zlib", aggregate.topComponents().get(1).component());
    }

    @Test
    void anEmptyListAggregatesToZero() {
        FindingAggregate aggregate = FindingAggregate.of(List.of(), 5);

        assertEquals(0, aggregate.totalItems());
        assertTrue(aggregate.bySeverity().isEmpty());
        assertTrue(aggregate.topComponents().isEmpty());
    }
}
