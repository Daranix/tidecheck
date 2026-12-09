package io.tidecheck.feature.reporting.domain;

import java.util.List;

/** Informational summary of the accepted risks and notes of a report. */
public record AnnotationCounts(int ignored, int active, int noted) {

    public static AnnotationCounts of(List<? extends ReportItem> findings) {
        int ignored = 0;
        int noted = 0;
        if (findings != null) {
            for (ReportItem finding : findings) {
                if (finding.ignored()) {
                    ignored++;
                }
                if (finding.note() != null && !finding.note().isBlank()) {
                    noted++;
                }
            }
        }
        int total = findings == null ? 0 : findings.size();
        return new AnnotationCounts(ignored, total - ignored, noted);
    }
}
