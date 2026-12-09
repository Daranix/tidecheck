package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Everything the code analysis report HTML template needs, already ordered and formatted. */
public record CodeReportModel(
        String locale,
        String type,
        boolean executive,
        boolean technical,
        boolean combined,
        String title,
        String generatedAt,
        String repositoryName,
        String gitUrl,
        String branch,
        String commit,
        String jobId,
        String jobStatus,
        String startedAt,
        String finishedAt,
        String duration,
        int fileCount,
        long lineCount,
        Branding branding,
        Map<String, String> labels,
        SeverityCounts severityCounts,
        AnnotationCounts annotationCounts,
        List<SeverityBar> severityBars,
        List<CodeSeverityGroup> groups,
        List<CodeReportFinding> topFindings,
        int totalFindings) {

    private static final int TOP_FINDINGS_LIMIT = 10;

    public static CodeReportModel of(
            CodeReportSource source,
            Branding branding,
            Map<String, String> labels,
            ReportType type,
            Locale locale,
            Instant generatedAt) {
        SeverityCounts severityCounts = SeverityCounts.of(source.findings());
        return new CodeReportModel(
                locale == null ? "en" : locale.getLanguage(),
                type.wireValue(),
                type.includesExecutive(),
                type.includesTechnical(),
                type == ReportType.COMBINED,
                ReportModel.title(type, labels),
                ReportFormat.TIMESTAMP.format(generatedAt == null ? Instant.now() : generatedAt),
                source.repositoryName(),
                source.gitUrl(),
                source.branch(),
                source.shortCommit(),
                source.jobId() == null ? "" : source.jobId().toString(),
                source.jobStatus(),
                ReportFormat.timestamp(source.startedAt()),
                ReportFormat.timestamp(source.finishedAt()),
                ReportFormat.duration(source.startedAt(), source.finishedAt(), labels),
                source.fileCount(),
                source.lineCount(),
                branding,
                labels,
                severityCounts,
                AnnotationCounts.of(source.findings()),
                ReportFormat.bars(severityCounts, labels),
                groups(source.findings(), labels),
                topFindings(source.findings()),
                source.findings().size());
    }

    static List<CodeSeverityGroup> groups(List<CodeReportFinding> findings, Map<String, String> labels) {
        List<CodeSeverityGroup> groups = new ArrayList<>();
        for (Severity severity : Severity.values()) {
            List<CodeReportFinding> matching = findings.stream()
                    .filter(finding -> finding.severity() == severity)
                    .sorted(Comparator
                            .comparing((CodeReportFinding finding) -> ReportModel.nullToEmpty(finding.filePath()))
                            .thenComparingInt(CodeReportFinding::startLine)
                            .thenComparing(finding -> ReportModel.nullToEmpty(finding.ruleId())))
                    .toList();
            if (!matching.isEmpty()) {
                groups.add(new CodeSeverityGroup(
                        severity.name(),
                        ReportFormat.severityCssClass(severity),
                        ReportFormat.severityLabel(severity, labels),
                        matching));
            }
        }
        return List.copyOf(groups);
    }

    private static List<CodeReportFinding> topFindings(List<CodeReportFinding> findings) {
        List<CodeReportFinding> selected = findings.stream()
                .filter(finding -> finding.severity() == Severity.CRITICAL || finding.severity() == Severity.HIGH)
                .toList();
        if (selected.isEmpty()) {
            selected = findings.stream().filter(finding -> finding.severity() == Severity.MEDIUM).toList();
        }
        if (selected.isEmpty()) {
            selected = findings;
        }
        return selected.stream().limit(TOP_FINDINGS_LIMIT).toList();
    }
}
