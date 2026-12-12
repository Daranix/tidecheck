package io.tidecheck.feature.scanning.domain;

import java.util.Locale;

/**
 * Severity of a scan log line, used to filter {@code inspect_scan_logs} output.
 *
 * <p>Lines carry their level as a {@code ERROR:}/{@code WARN:} prefix; anything else is
 * {@link #INFO}. A filter is a minimum level, so {@code WARN} also returns errors.
 */
public enum ScanLogLevel {
    INFO,
    WARN,
    ERROR;

    /** Parses a level filter; blank means no filter and an unknown value is rejected. */
    public static ScanLogLevel parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "INFO" -> INFO;
            case "WARN", "WARNING" -> WARN;
            case "ERROR" -> ERROR;
            default -> throw new IllegalArgumentException(
                    "level must be one of INFO, WARN or ERROR (got: " + value + ")");
        };
    }

    /** Whether a line at {@code line} severity passes a filter at this minimum level. */
    public boolean includes(ScanLogLevel line) {
        return line != null && line.ordinal() >= ordinal();
    }

    /** Classifies a log line from its level prefix, defaulting to {@link #INFO}. */
    public static ScanLogLevel ofLine(String line) {
        if (line == null) {
            return INFO;
        }
        int timestampEnd = line.indexOf("] ");
        String body = (timestampEnd >= 0 ? line.substring(timestampEnd + 2) : line).stripLeading();
        if (body.startsWith("ERROR:")) {
            return ERROR;
        }
        if (body.startsWith("WARN:")) {
            return WARN;
        }
        return INFO;
    }
}
