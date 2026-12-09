package io.tidecheck.feature.reporting.domain;

import java.util.Locale;

/** The report flavors offered from the scan detail page. */
public enum ReportType {

    EXECUTIVE("executive"),
    TECHNICAL("technical"),
    COMBINED("combined");

    private final String wireValue;

    ReportType(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public boolean includesExecutive() {
        return this != TECHNICAL;
    }

    public boolean includesTechnical() {
        return this != EXECUTIVE;
    }

    /** Defaults to the executive report when no value is supplied. */
    public static ReportType fromWire(String value) {
        if (value == null || value.isBlank()) {
            return EXECUTIVE;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (ReportType type : values()) {
            if (type.wireValue.equals(normalized)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown report type: " + value);
    }
}
