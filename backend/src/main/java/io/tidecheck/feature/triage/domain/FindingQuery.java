package io.tidecheck.feature.triage.domain;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Additional filters applied in memory on top of the database-backed base search of the
 * triage context: multiple severities, an exact vulnerability id, a created-at range and
 * whether a fixed version is known.
 *
 * <p>An empty set or a {@code null} value means that filter is not applied. Both date bounds
 * are inclusive and a finding without {@code createdAt} never matches an active date range.
 * {@code hasFix} is tri-state: {@code null} keeps every finding, {@code true} keeps only findings
 * with a reported fixed version and {@code false} only those without one.
 */
public record FindingQuery(
        Set<Finding.Severity> severities,
        String vulnId,
        Instant createdAfter,
        Instant createdBefore,
        Boolean hasFix) {

    public FindingQuery {
        severities = severities == null ? Set.of() : Set.copyOf(severities);
        vulnId = vulnId == null || vulnId.isBlank() ? null : vulnId.trim();
    }

    public static FindingQuery none() {
        return new FindingQuery(Set.of(), null, null, null, null);
    }

    /** True when {@code view} satisfies every active filter. */
    public boolean matches(FindingView view) {
        if (!severities.isEmpty()
                && (view.severity() == null || !severities.contains(view.severity()))) {
            return false;
        }
        if (vulnId != null
                && (view.vulnId() == null || !vulnId.equalsIgnoreCase(view.vulnId()))) {
            return false;
        }
        if (createdAfter != null
                && (view.createdAt() == null || view.createdAt().isBefore(createdAfter))) {
            return false;
        }
        if (createdBefore != null
                && (view.createdAt() == null || view.createdAt().isAfter(createdBefore))) {
            return false;
        }
        if (hasFix != null) {
            boolean fixed = view.fixedVersion() != null && !view.fixedVersion().isBlank();
            if (fixed != hasFix) {
                return false;
            }
        }
        return true;
    }

    /** Keeps the findings that satisfy every active filter, preserving their order. */
    public List<FindingView> apply(List<FindingView> views) {
        return views.stream().filter(this::matches).toList();
    }
}
