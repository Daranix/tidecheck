package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.util.List;

/** Finding totals per severity, in the canonical severity order. */
public record SeverityCounts(int critical, int high, int medium, int low, int info, int unknown) {

    public static SeverityCounts of(List<? extends ReportItem> findings) {
        int critical = 0;
        int high = 0;
        int medium = 0;
        int low = 0;
        int info = 0;
        int unknown = 0;
        if (findings != null) {
            for (ReportItem finding : findings) {
                switch (finding.severity()) {
                    case CRITICAL -> critical++;
                    case HIGH -> high++;
                    case MEDIUM -> medium++;
                    case LOW -> low++;
                    case INFO -> info++;
                    default -> unknown++;
                }
            }
        }
        return new SeverityCounts(critical, high, medium, low, info, unknown);
    }

    public int total() {
        return critical + high + medium + low + info + unknown;
    }

    public int count(Severity severity) {
        return switch (severity) {
            case CRITICAL -> critical;
            case HIGH -> high;
            case MEDIUM -> medium;
            case LOW -> low;
            case INFO -> info;
            default -> unknown;
        };
    }

    public int max() {
        return Math.max(Math.max(Math.max(critical, high), Math.max(medium, low)), Math.max(info, unknown));
    }
}
