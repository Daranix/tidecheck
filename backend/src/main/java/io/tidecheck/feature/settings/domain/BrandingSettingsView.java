package io.tidecheck.feature.settings.domain;

/** Branding applied to generated PDF reports. The logo is a base64 image data URI. */
public record BrandingSettingsView(
        String companyName,
        String logo,
        String footerNote,
        String accentColor) {

    public boolean logoConfigured() {
        return logo != null && !logo.isBlank();
    }
}
