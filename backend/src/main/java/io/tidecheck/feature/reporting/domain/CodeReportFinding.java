package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;

/** One Semgrep finding projected into the code analysis report model. */
public record CodeReportFinding(
        String ruleId,
        Severity severity,
        String filePath,
        int startLine,
        int endLine,
        String message,
        String codeSnippet,
        boolean ignored,
        String note) implements ReportItem {

    public CodeReportFinding {
        severity = severity == null ? Severity.UNKNOWN : severity;
        filePath = filePath == null ? "" : filePath;
    }

    public boolean hasSnippet() {
        return codeSnippet != null && !codeSnippet.isBlank();
    }

    public boolean hasNote() {
        return note != null && !note.isBlank();
    }

    public String location() {
        return filePath + ":" + lineRange();
    }

    public String lineRange() {
        return endLine > startLine ? startLine + "-" + endLine : String.valueOf(startLine);
    }

    public String severityCssClass() {
        return ReportFormat.severityCssClass(severity);
    }
}
