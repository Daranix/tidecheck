package io.tidecheck.feature.mcp.application;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingView;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Severity ordering and counting shared by the finding and scan tool classes. */
public final class FindingSummary {

    private FindingSummary() {
    }

    public static Map<String, Long> countBySeverity(List<FindingView> findings) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Finding.Severity severity : Finding.Severity.values()) {
            long count = findings.stream().filter(finding -> finding.severity() == severity).count();
            if (count > 0) {
                counts.put(severity.name(), count);
            }
        }
        return counts;
    }

    public static List<FindingView> sortBySeverityThenId(List<FindingView> findings) {
        return findings.stream()
                .sorted(Comparator
                        .comparingInt((FindingView finding) -> severityRank(finding.severity()))
                        .thenComparing(FindingView::id, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    public static int severityRank(Finding.Severity severity) {
        if (severity == null) {
            return 99;
        }
        return switch (severity) {
            case CRITICAL -> 0;
            case HIGH -> 1;
            case MEDIUM -> 2;
            case LOW -> 3;
            case INFO -> 4;
            case UNKNOWN -> 5;
        };
    }
}
