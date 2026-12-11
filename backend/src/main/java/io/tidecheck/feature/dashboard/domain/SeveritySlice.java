package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.domain.Finding;

/** One severity slice; count and percent always come from the same calculation. */
public record SeveritySlice(Finding.Severity severity, long count, int percent) {

    /** Builds a slice whose percent is relative to the total findings, rounded like the UI. */
    public static SeveritySlice of(Finding.Severity severity, long count, long total) {
        int percent = total > 0 ? (int) Math.round((count * 100.0) / total) : 0;
        return new SeveritySlice(severity, count, percent);
    }
}
