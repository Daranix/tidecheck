package io.tidecheck.feature.scanning.domain;

public enum Severity {
    CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN;

    public static Severity from(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        return switch (value.trim().toUpperCase()) {
            case "CRITICAL", "FATAL" -> CRITICAL;
            case "HIGH" -> HIGH;
            case "MEDIUM", "WARN", "WARNING", "MODERATE" -> MEDIUM;
            case "LOW", "MINOR", "NEGLIGIBLE" -> LOW;
            case "INFO", "INFORMATIONAL" -> INFO;
            default -> UNKNOWN;
        };
    }
}
