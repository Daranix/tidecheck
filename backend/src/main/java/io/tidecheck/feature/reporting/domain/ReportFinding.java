package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;

/** One normalized finding projected into the report model. */
public record ReportFinding(
        String vulnId,
        Severity severity,
        String scanner,
        String component,
        String version,
        String detail,
        String status) implements ReportItem {

    public ReportFinding {
        severity = severity == null ? Severity.UNKNOWN : severity;
        status = status == null || status.isBlank() ? "OPEN" : status;
    }

    public boolean hasVersion() {
        return version != null && !version.isBlank();
    }

    public boolean hasDetail() {
        return detail != null && !detail.isBlank();
    }

    public String severityCssClass() {
        return "sev-" + severity.name().toLowerCase(java.util.Locale.ROOT);
    }
}
