package io.tidecheck.feature.settings.domain;

public record AiProviderUpdate(
        AiProviderMode mode,
        String endpoint,
        String modelId,
        String apiKey,
        Boolean clearApiKey,
        String reasoningEffort,
        Boolean requireConfirmation) {
}
