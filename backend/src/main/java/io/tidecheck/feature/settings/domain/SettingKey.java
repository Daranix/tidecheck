package io.tidecheck.feature.settings.domain;

import java.util.Optional;

/** Closed registry of keys persisted in {@code app_settings}. */
public enum SettingKey {
    SCAN_DEFAULT_SCANNERS("scan.defaultScanners", "trivy,grype"),
    AI_PROVIDER_MODE("ai.provider.mode", "none"),
    AI_PROVIDER_ENDPOINT("ai.provider.endpoint", ""),
    AI_PROVIDER_MODEL_ID("ai.provider.modelId", ""),
    AI_PROVIDER_API_KEY("ai.provider.apiKey", ""),
    AI_PROVIDER_REASONING_EFFORT("ai.provider.reasoningEffort", "medium"),
    AI_PROVIDER_REQUIRE_CONFIRMATION("ai.provider.requireConfirmation", "false");

    private final String key;
    private final String defaultValue;

    SettingKey(String key, String defaultValue) {
        this.key = key;
        this.defaultValue = defaultValue;
    }

    public String key() {
        return key;
    }

    public String defaultValue() {
        return defaultValue;
    }

    public static Optional<SettingKey> fromKey(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        String trimmed = key.trim();
        for (SettingKey candidate : values()) {
            if (candidate.key.equals(trimmed)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
