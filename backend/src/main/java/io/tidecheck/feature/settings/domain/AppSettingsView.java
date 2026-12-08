package io.tidecheck.feature.settings.domain;

import java.time.Instant;

public record AppSettingsView(
        GeneralSettingsView general,
        AiProviderSettingsView ai,
        CapabilitiesView capabilities,
        String updatedBy,
        Instant updatedAt) {
}
