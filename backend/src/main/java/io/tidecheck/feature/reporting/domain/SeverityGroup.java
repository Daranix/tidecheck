package io.tidecheck.feature.reporting.domain;

import java.util.List;

/** Findings of one severity, already ordered by package and vulnerability. */
public record SeverityGroup(String severity, String cssClass, String label, List<ReportFinding> findings) {

    public SeverityGroup {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
