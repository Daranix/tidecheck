package io.tidecheck.feature.reporting.domain;

/** Operator-configurable identity shown on every generated report. */
public record Branding(String companyName, String logoDataUri, String footerNote, String accentColor) {

    public static final String DEFAULT_ACCENT = "#0f766e";

    public Branding {
        companyName = companyName == null ? "" : companyName.trim();
        logoDataUri = logoDataUri == null ? "" : logoDataUri.trim();
        footerNote = footerNote == null ? "" : footerNote.trim();
        accentColor = accentColor == null || accentColor.isBlank() ? DEFAULT_ACCENT : accentColor.trim();
    }

    public static Branding defaults() {
        return new Branding("", "", "", DEFAULT_ACCENT);
    }

    public boolean hasLogo() {
        return !logoDataUri.isBlank();
    }

    public boolean hasFooterNote() {
        return !footerNote.isBlank();
    }

    public String displayName() {
        return companyName.isBlank() ? "Tidecheck" : companyName;
    }
}
