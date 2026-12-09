package io.tidecheck.feature.settings.domain;

/**
 * Branding update request. {@code logo} is tri-state: {@code null} keeps the stored logo,
 * a blank string clears it, and a base64 PNG/SVG data URI replaces it.
 */
public record BrandingSettingsUpdate(
        String companyName,
        String logo,
        String footerNote,
        String accentColor) {
}
