package io.tidecheck.feature.settings.domain;

public record AiProviderSettingsView(
        AiProviderMode mode,
        String endpoint,
        String endpointHost,
        String modelId,
        boolean apiKeyConfigured,
        String reasoningEffort,
        boolean requireConfirmation) {
}
