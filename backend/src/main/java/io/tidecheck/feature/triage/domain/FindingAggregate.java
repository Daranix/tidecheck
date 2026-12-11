package io.tidecheck.feature.triage.domain;

import io.tidecheck.domain.Finding;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Severity and component aggregates over the whole filtered finding set.
 *
 * <p>It is built from database counts, never from a page of findings, so the UI summary
 * stays stable while the user paginates and the backend never materializes the table.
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

        public ComponentCount {
            bySeverity = bySeverity == null ? Map.of() : Map.copyOf(bySeverity);
        }
    }

    public FindingAggregate {
        bySeverity = bySeverity == null ? Map.of() : Map.copyOf(bySeverity);
        topComponents = topComponents == null ? List.of() : List.copyOf(topComponents);
    }

    /**
     * Builds the aggregate from SQL counts: the total and severity totals of the whole set,
     * plus the per-component rows. Components keep the historical ranking (most affected
     * first, ties by name) and are capped at {@code limit}.
     */
    public static FindingAggregate fromCounts(
            long totalItems,
            Map<Finding.Severity, Long> bySeverity,
            List<ComponentCount> components,
            int limit) {
        List<ComponentCount> ranked = new ArrayList<>(components == null ? List.of() : components);
        ranked.sort(Comparator.comparingLong(ComponentCount::total).reversed()
                .thenComparing(ComponentCount::component));
        int resolvedLimit = Math.max(0, limit);
        return new FindingAggregate(
                totalItems,
                bySeverity,
                ranked.subList(0, Math.min(resolvedLimit, ranked.size())));
    }
}
