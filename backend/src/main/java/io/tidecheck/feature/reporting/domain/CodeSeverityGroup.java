package io.tidecheck.feature.reporting.domain;

import java.util.List;

/** Code findings of one severity, already ordered by file and line. */
public record CodeSeverityGroup(
        String severity,
        String cssClass,
        String label,
        List<CodeReportFinding> findings) {

    public CodeSeverityGroup {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
