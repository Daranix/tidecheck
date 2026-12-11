package io.tidecheck.feature.settings.domain;

import java.util.Optional;

/** Closed registry of keys persisted in {@code app_settings}. */
public enum SettingKey {
    SCAN_DEFAULT_SCANNERS("scan.defaultScanners", "trivy,grype"),
    /** Blank means "no override": the {@code tidecheck.scan.max-concurrent-jobs} environment default applies. */
    SCAN_MAX_CONCURRENT_JOBS("scan.maxConcurrentJobs", ""),
    AI_PROVIDER_MODE("ai.provider.mode", "none"),
    AI_PROVIDER_ENDPOINT("ai.provider.endpoint", ""),
    AI_PROVIDER_MODEL_ID("ai.provider.modelId", ""),
    AI_PROVIDER_API_KEY("ai.provider.apiKey", ""),
    AI_PROVIDER_REASONING_EFFORT("ai.provider.reasoningEffort", "medium"),
    AI_PROVIDER_REQUIRE_CONFIRMATION("ai.provider.requireConfirmation", "false"),
    REPORT_COMPANY_NAME("report.companyName", ""),
    REPORT_LOGO("report.logo", ""),
    REPORT_FOOTER_NOTE("report.footerNote", ""),
    REPORT_ACCENT_COLOR("report.accentColor", "#0f766e");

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
