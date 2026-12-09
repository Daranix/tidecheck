package io.tidecheck.feature.reporting.domain;

import java.util.List;
import java.util.Locale;

/** Finding totals per triage status. */
public record TriageCounts(int open, int triaged, int resolved, int ignored) {

    public static TriageCounts of(List<? extends ReportItem> findings) {
        int open = 0;
        int triaged = 0;
        int resolved = 0;
        int ignored = 0;
        if (findings != null) {
            for (ReportItem finding : findings) {
                switch (finding.status() == null ? "" : finding.status().trim().toUpperCase(Locale.ROOT)) {
                    case "TRIAGED" -> triaged++;
                    case "RESOLVED" -> resolved++;
                    case "IGNORED" -> ignored++;
                    default -> open++;
                }
            }
        }
        return new TriageCounts(open, triaged, resolved, ignored);
    }

    public int total() {
        return open + triaged + resolved + ignored;
    }
}
