package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Formatting shared by the scan and the code analysis report models. */
public final class ReportFormat {

    public static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private ReportFormat() {
    }

    public static String timestamp(Instant value) {
        return value == null ? "" : TIMESTAMP.format(value);
    }

    public static String duration(Instant start, Instant end, Map<String, String> labels) {
        if (start == null || end == null) {
            return labels.get("notAvailable");
        }
        long seconds = Math.max(0, Duration.between(start, end).toSeconds());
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

    public static String severityKey(Severity severity) {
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

    public static List<SeverityBar> bars(SeverityCounts counts, Map<String, String> labels) {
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
}
