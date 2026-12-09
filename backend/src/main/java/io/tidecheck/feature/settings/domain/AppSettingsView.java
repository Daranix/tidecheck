package io.tidecheck.feature.settings.domain;

import java.time.Instant;

public record AppSettingsView(
        GeneralSettingsView general,
        BrandingSettingsView branding,
        AiProviderSettingsView ai,
        CapabilitiesView capabilities,
        String updatedBy,
        Instant updatedAt) {
}
