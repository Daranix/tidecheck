package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Everything the HTML template needs, already ordered and formatted. */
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
        TriageCounts triageCounts,
        List<SeverityBar> severityBars,
        List<SeverityGroup> groups,
        List<ReportFinding> topFindings,
        boolean rawReportAvailable,
        int totalFindings) {

    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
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
                TIMESTAMP.format(generatedAt == null ? Instant.now() : generatedAt),
                source.imageReference(),
                source.imageDigest(),
                source.scanJobId() == null ? "" : source.scanJobId().toString(),
                source.scanStatus(),
                source.scanners(),
                String.join(", ", source.scanners()),
                source.triggeredBy(),
                timestamp(source.startedAt()),
                timestamp(source.finishedAt()),
                duration(source.startedAt(), source.finishedAt(), labels),
                branding,
                labels,
                severityCounts,
                TriageCounts.of(source.findings()),
                bars(severityCounts, labels),
                groups(source.findings(), labels),
                topFindings(source.findings()),
                source.rawReportAvailable(),
                source.findings().size());
    }

    private static String title(ReportType type, Map<String, String> labels) {
        return switch (type) {
            case EXECUTIVE -> labels.get("executiveTitle");
            case TECHNICAL -> labels.get("technicalTitle");
            case COMBINED -> labels.get("combinedTitle");
        };
    }

    private static String timestamp(Instant value) {
        return value == null ? "" : TIMESTAMP.format(value);
    }

    private static String duration(Instant start, Instant end, Map<String, String> labels) {
        if (start == null && end == null) {
            return labels.get("notAvailable");
        }
        if (start == null || end == null) {
            return labels.get("notAvailable");
        }
        Duration elapsed = Duration.between(start, end);
        long seconds = Math.max(0, elapsed.toSeconds());
        if (seconds < 1) {
            return "< 1s";
        }
        long minutes = seconds / 60;
        long remaining = seconds % 60;
        return minutes > 0 ? minutes + "m " + remaining + "s" : remaining + "s";
    }

    public static String severityLabel(Severity severity, Map<String, String> labels) {
        return labels.getOrDefault(severityKey(severity), labels.get("severityUnknown"));
    }

    private static String severityKey(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "severityCritical";
            case HIGH -> "severityHigh";
            case MEDIUM -> "severityMedium";
            case LOW -> "severityLow";
            case INFO -> "severityInfo";
            default -> "severityUnknown";
        };
    }

    public static String severityColor(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "#b91c1c";
            case HIGH -> "#ea580c";
            case MEDIUM -> "#ca8a04";
            case LOW -> "#2563eb";
            case INFO -> "#6b7280";
            default -> "#9ca3af";
        };
    }

    public static String severityCssClass(Severity severity) {
        return "sev-" + severity.name().toLowerCase(Locale.ROOT);
    }

    private static List<SeverityBar> bars(SeverityCounts counts, Map<String, String> labels) {
        int max = Math.max(1, counts.max());
        List<SeverityBar> bars = new ArrayList<>();
        for (Severity severity : Severity.values()) {
            int count = counts.count(severity);
            if (count == 0) {
                continue;
            }
            bars.add(new SeverityBar(
                    severityCssClass(severity),
                    severityLabel(severity, labels),
                    severityColor(severity),
                    count,
                    Math.max(2, Math.round(count * 100f / max))));
        }
        return List.copyOf(bars);
    }

    private static List<SeverityGroup> groups(List<ReportFinding> findings, Map<String, String> labels) {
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
                        severityCssClass(severity),
                        severityLabel(severity, labels),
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

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
