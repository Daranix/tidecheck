package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Everything the scan report HTML template needs, already ordered and formatted. */
public record ReportModel(
        String locale,
        String type,
        boolean executive,
        boolean technical,
        boolean combined,
        String title,
        String generatedAt,
        String imageReference,
        String imageDigest,
        String scanJobId,
        String scanStatus,
        List<String> scanners,
        String scannerList,
        String triggeredBy,
        String startedAt,
        String finishedAt,
        String duration,
        Branding branding,
        Map<String, String> labels,
        SeverityCounts severityCounts,
        AnnotationCounts annotationCounts,
        List<SeverityBar> severityBars,
        List<SeverityGroup> groups,
        List<ReportFinding> topFindings,
        boolean rawReportAvailable,
        int totalFindings) {

    private static final int TOP_FINDINGS_LIMIT = 10;

    public static ReportModel of(
            ScanReportSource source,
            Branding branding,
            Map<String, String> labels,
            ReportType type,
            Locale locale,
            Instant generatedAt) {
        SeverityCounts severityCounts = SeverityCounts.of(source.findings());
        return new ReportModel(
                locale == null ? "en" : locale.getLanguage(),
                type.wireValue(),
                type.includesExecutive(),
                type.includesTechnical(),
                type == ReportType.COMBINED,
                title(type, labels),
                ReportFormat.TIMESTAMP.format(generatedAt == null ? Instant.now() : generatedAt),
                source.imageReference(),
                source.imageDigest(),
                source.scanJobId() == null ? "" : source.scanJobId().toString(),
                source.scanStatus(),
                source.scanners(),
                String.join(", ", source.scanners()),
                source.triggeredBy(),
                ReportFormat.timestamp(source.startedAt()),
                ReportFormat.timestamp(source.finishedAt()),
                ReportFormat.duration(source.startedAt(), source.finishedAt(), labels),
                branding,
                labels,
                severityCounts,
                AnnotationCounts.of(source.findings()),
                ReportFormat.bars(severityCounts, labels),
                groups(source.findings(), labels),
                topFindings(source.findings()),
                source.rawReportAvailable(),
                source.findings().size());
    }

    static String title(ReportType type, Map<String, String> labels) {
        return switch (type) {
            case EXECUTIVE -> labels.get("executiveTitle");
            case TECHNICAL -> labels.get("technicalTitle");
            case COMBINED -> labels.get("combinedTitle");
        };
    }

    static List<SeverityGroup> groups(List<ReportFinding> findings, Map<String, String> labels) {
        List<SeverityGroup> groups = new ArrayList<>();
        for (Severity severity : Severity.values()) {
            List<ReportFinding> matching = findings.stream()
                    .filter(finding -> finding.severity() == severity)
                    .sorted(Comparator
                            .comparing((ReportFinding finding) -> nullToEmpty(finding.component()))
                            .thenComparing(finding -> nullToEmpty(finding.vulnId())))
                    .toList();
            if (!matching.isEmpty()) {
                groups.add(new SeverityGroup(
                        severity.name(),
                        ReportFormat.severityCssClass(severity),
                        ReportFormat.severityLabel(severity, labels),
                        matching));
            }
        }
        return List.copyOf(groups);
    }

    private static List<ReportFinding> topFindings(List<ReportFinding> findings) {
        List<ReportFinding> selected = findings.stream()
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

    static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
