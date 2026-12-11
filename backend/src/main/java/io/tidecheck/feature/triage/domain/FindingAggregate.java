package io.tidecheck.feature.triage.domain;

import io.tidecheck.domain.Finding;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Severity and component aggregates over the whole filtered finding set.
 *
 * <p>It is computed from every finding that matches the active filters, never from a
 * single page, so the UI summary stays stable while the user paginates.
 */
public record FindingAggregate(
        long totalItems,
        Map<Finding.Severity, Long> bySeverity,
        List<ComponentCount> topComponents) {

    /** Findings of one component, split by severity. */
    public record ComponentCount(
            String component,
            long total,
            Map<Finding.Severity, Long> bySeverity) {
    }

    public FindingAggregate {
        bySeverity = bySeverity == null ? Map.of() : Map.copyOf(bySeverity);
        topComponents = topComponents == null ? List.of() : List.copyOf(topComponents);
    }

    /** Aggregates the full filtered list and keeps the {@code limit} most affected components. */
    public static FindingAggregate of(List<FindingView> findings, int limit) {
        Map<Finding.Severity, Long> counts = new EnumMap<>(Finding.Severity.class);
        Map<String, Map<Finding.Severity, Long>> byComponent = new LinkedHashMap<>();
        for (FindingView finding : findings) {
            Finding.Severity severity = finding.severity() == null
                    ? Finding.Severity.UNKNOWN
                    : finding.severity();
            String component = finding.component() == null ? "" : finding.component();
            counts.merge(severity, 1L, Long::sum);
            byComponent
                    .computeIfAbsent(component, key -> new EnumMap<>(Finding.Severity.class))
                    .merge(severity, 1L, Long::sum);
        }
        List<ComponentCount> components = new ArrayList<>();
        for (Map.Entry<String, Map<Finding.Severity, Long>> entry : byComponent.entrySet()) {
            long total = entry.getValue().values().stream().mapToLong(Long::longValue).sum();
            components.add(new ComponentCount(entry.getKey(), total, entry.getValue()));
        }
        components.sort(Comparator.comparingLong(ComponentCount::total).reversed()
                .thenComparing(ComponentCount::component));
        int resolvedLimit = Math.max(0, limit);
        return new FindingAggregate(
                findings.size(),
                counts,
                components.subList(0, Math.min(resolvedLimit, components.size())));
    }
}
