package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FindingAggregateTest {

    private static FindingAggregate.ComponentCount component(
            String name, Map<Finding.Severity, Long> bySeverity) {
        long total = bySeverity.values().stream().mapToLong(Long::longValue).sum();
        return new FindingAggregate.ComponentCount(name, total, bySeverity);
    }

    @Test
    void keepsTheTotalAndTheSeverityCountsOfTheWholeSet() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(
                1_200,
                Map.of(Finding.Severity.CRITICAL, 100L, Finding.Severity.HIGH, 1_100L),
                Map.of(),
                List.of(),
                25);

        assertEquals(1_200, aggregate.totalItems());
        assertEquals(100, aggregate.bySeverity().get(Finding.Severity.CRITICAL));
        assertEquals(1_100, aggregate.bySeverity().get(Finding.Severity.HIGH));
    }

    @Test
    void ranksComponentsByTotalFindingsThenByName() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(5, Map.of(), Map.of(), List.of(
                component("zlib", Map.of(Finding.Severity.LOW, 1L)),
                component("openssl",
                        Map.of(Finding.Severity.CRITICAL, 1L, Finding.Severity.HIGH, 2L)),
                component("curl", Map.of(Finding.Severity.HIGH, 1L))), 25);

        assertEquals(
                List.of("openssl", "curl", "zlib"),
                aggregate.topComponents().stream()
                        .map(FindingAggregate.ComponentCount::component)
                        .toList());
        assertEquals(3, aggregate.topComponents().get(0).total());
    }

    @Test
    void limitsTheComponentListToTheRequestedNumber() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(4, Map.of(), Map.of(), List.of(
                component("curl", Map.of(Finding.Severity.HIGH, 1L)),
                component("openssl", Map.of(Finding.Severity.HIGH, 2L)),
                component("zlib", Map.of(Finding.Severity.LOW, 1L))), 2);

        assertEquals(2, aggregate.topComponents().size());
        assertEquals("openssl", aggregate.topComponents().get(0).component());
        assertEquals("curl", aggregate.topComponents().get(1).component());
    }

    @Test
    void keepsThePerComponentSeverityBreakdown() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(3, Map.of(), Map.of(), List.of(
                component("openssl", Map.of(
                        Finding.Severity.CRITICAL, 1L, Finding.Severity.HIGH, 2L))), 25);

        FindingAggregate.ComponentCount openssl = aggregate.topComponents().get(0);
        assertEquals(3, openssl.total());
        assertEquals(1, openssl.bySeverity().get(Finding.Severity.CRITICAL));
        assertEquals(2, openssl.bySeverity().get(Finding.Severity.HIGH));
    }

    @Test
    void keepsThePerScannerSeverityBreakdown() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(
                3,
                Map.of(Finding.Severity.CRITICAL, 1L, Finding.Severity.HIGH, 2L),
                Map.of(
                        "trivy", Map.of(Finding.Severity.CRITICAL, 1L, Finding.Severity.HIGH, 1L),
                        "grype", Map.of(Finding.Severity.HIGH, 1L)),
                List.of(),
                25);

        assertEquals(2, aggregate.byScanner().get("trivy").values().stream()
                .mapToLong(Long::longValue).sum());
        assertEquals(1, aggregate.byScanner().get("grype").get(Finding.Severity.HIGH));
        assertEquals(1, aggregate.byScanner().get("trivy").get(Finding.Severity.CRITICAL));
    }

    @Test
    void anEmptyAggregateIsZero() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(0, Map.of(), Map.of(), List.of(), 25);

        assertEquals(0, aggregate.totalItems());
        assertTrue(aggregate.bySeverity().isEmpty());
        assertTrue(aggregate.topComponents().isEmpty());
    }

    @Test
    void aZeroLimitDropsEveryComponent() {
        FindingAggregate aggregate = FindingAggregate.fromCounts(1, Map.of(), Map.of(), List.of(
                component("openssl", Map.of(Finding.Severity.HIGH, 1L))), 0);

        assertTrue(aggregate.topComponents().isEmpty());
    }
}
