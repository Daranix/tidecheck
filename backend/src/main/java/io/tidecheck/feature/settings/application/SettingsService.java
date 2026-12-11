package io.tidecheck.feature.settings.application;

import io.tidecheck.feature.settings.domain.AiProviderUpdate;
import io.tidecheck.feature.settings.domain.BrandingSettingsUpdate;
import io.tidecheck.feature.settings.domain.BrandingSettingsView;
import io.tidecheck.feature.settings.domain.GeneralSettingsUpdate;
import io.tidecheck.feature.settings.domain.AppSettingsView;
import io.tidecheck.feature.settings.domain.CapabilitiesView;
import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
import io.tidecheck.feature.settings.domain.GeneralSettingsView;
import io.tidecheck.feature.settings.domain.ScanSettingsUpdate;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.feature.settings.ports.out.SettingsStore;
import io.tidecheck.feature.settings.domain.SettingKey;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.api.FieldValidationException;
import io.tidecheck.domain.AppSetting;
import io.tidecheck.feature.scanning.application.ScanJobService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Owns persisted application settings backed by the closed {@link SettingKey} registry.
 * Secrets (such as {@link SettingKey#AI_PROVIDER_API_KEY}) are never returned in read models.
 */
@ApplicationScoped
public class SettingsService {

    private static final Set<String> VALID_REASONING_EFFORTS = Set.of("low", "medium", "high");
    private static final String CHAT_COMPLETIONS_SUFFIX = "/chat/completions";
    private static final Pattern ACCENT_COLOR = Pattern.compile("^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$");
    private static final int MAX_COMPANY_NAME = 120;
    private static final int MAX_FOOTER_NOTE = 240;
    private static final int MAX_LOGO_BYTES = 256 * 1024;

    public static final int MIN_SCAN_CONCURRENCY = 1;
    public static final int MAX_SCAN_CONCURRENCY = 32;

    private final SettingsStore store;
    private final int scanConcurrencyDefault;

    @Inject
    public SettingsService(
            SettingsStore store,
            @ConfigProperty(name = "tidecheck.scan.max-concurrent-jobs", defaultValue = "5")
                    int scanConcurrencyDefault) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.scanConcurrencyDefault = scanConcurrencyDefault;
    }

    public AppSettingsView read() {
        Map<String, AppSetting> byKey = loadByKey();
        GeneralSettingsView general = readGeneral(byKey);
        AiProviderSettingsView ai = readAi(byKey);
        boolean aiEnabled = isConfigured(ai);
        CapabilitiesView capabilities = new CapabilitiesView(aiEnabled, aiEnabled);

        AppSetting latest = byKey.values().stream()
                .filter(setting -> setting.updatedAt != null)
                .max(Comparator.comparing(setting -> setting.updatedAt))
                .orElse(null);

        return new AppSettingsView(
                general,
                readBranding(byKey),
                ai,
                capabilities,
                latest == null ? null : latest.updatedBy,
                latest == null ? null : latest.updatedAt);
    }

    public GeneralSettingsView general() {
        return readGeneral(loadByKey());
    }

    public AiProviderSettingsView ai() {
        return readAi(loadByKey());
    }

    public BrandingSettingsView branding() {
        return readBranding(loadByKey());
    }

    public CapabilitiesView capabilities() {
        boolean aiEnabled = isConfigured(ai());
        return new CapabilitiesView(aiEnabled, aiEnabled);
    }

    private static boolean isConfigured(AiProviderSettingsView ai) {
        return ai != null
                && ai.mode() == AiProviderMode.OPENAI_COMPATIBLE
                && ai.endpoint() != null
                && !ai.endpoint().isBlank()
                && ai.modelId() != null
                && !ai.modelId().isBlank();
    }

    /** Internal accessor for upstream calls only; never serialize this value in any response. */
    public String apiKey() {
        return store.findByKey(SettingKey.AI_PROVIDER_API_KEY.key())
                .map(setting -> setting.settingValue)
                .map(UpstreamAiClient::normalizeApiKey)
                .orElse("");
    }

    @Transactional
    public AppSettingsView updateGeneral(GeneralSettingsUpdate request, String actor) {
        List<String> scanners = validateScanners(request == null ? null : request.defaultScanners());
        Instant now = Instant.now();
        String effectiveActor = normalizeActor(actor);
        upsert(SettingKey.SCAN_DEFAULT_SCANNERS, String.join(",", scanners), now, effectiveActor);
        return read();
    }

    /**
     * Effective scan worker concurrency. The stored override wins over the
     * {@code tidecheck.scan.max-concurrent-jobs} environment default, and the value is
     * resolved on every call so a settings change applies without a restart.
     */
    @Transactional
    public int scanConcurrency() {
        String raw = store.findByKey(SettingKey.SCAN_MAX_CONCURRENT_JOBS.key())
                .map(setting -> setting.settingValue)
                .orElse(null);
        return resolveScanConcurrency(raw);
    }

    @Transactional
    public int updateScanConcurrency(ScanSettingsUpdate request, String actor) {
        Integer requested = request == null ? null : request.maxConcurrentScans();
        if (requested == null
                || requested < MIN_SCAN_CONCURRENCY
                || requested > MAX_SCAN_CONCURRENCY) {
            String message = "Scan concurrency must be between "
                    + MIN_SCAN_CONCURRENCY + " and " + MAX_SCAN_CONCURRENCY;
            throw new FieldValidationException(message, Map.of("maxConcurrentScans", message));
        }
        upsert(
                SettingKey.SCAN_MAX_CONCURRENT_JOBS,
                Integer.toString(requested),
                Instant.now(),
                normalizeActor(actor));
        return requested;
    }

    private int resolveScanConcurrency(String raw) {
        int fallback = clampScanConcurrency(scanConcurrencyDefault);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return clampScanConcurrency(Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int clampScanConcurrency(int value) {
        return Math.max(MIN_SCAN_CONCURRENCY, Math.min(MAX_SCAN_CONCURRENCY, value));
    }

    @Transactional
    public AppSettingsView updateAi(AiProviderUpdate request, String actor) {
        if (request == null || request.mode() == null) {
            throw new FieldValidationException(
                    "mode is required",
                    Map.of("mode", "AI provider mode is required"));
        }

        Map<String, String> fields = new LinkedHashMap<>();
        String normalizedEndpoint = null;
        String normalizedModelId = null;

        if (request.mode() == AiProviderMode.OPENAI_COMPATIBLE) {
            try {
                normalizedEndpoint = normalizeAndValidateEndpoint(request.endpoint());
            } catch (IllegalArgumentException exception) {
                fields.put("endpoint", exception.getMessage());
            }
            if (request.modelId() == null || request.modelId().isBlank()) {
                fields.put("modelId", "Model ID is required");
            } else {
                normalizedModelId = request.modelId().trim();
            }
        }

        String normalizedEffort = normalizeReasoningEffort(request.reasoningEffort(), fields);
        if (!fields.isEmpty()) {
            String message = fields.values().iterator().next();
            throw new FieldValidationException(message, fields);
        }

        Instant now = Instant.now();
        String effectiveActor = normalizeActor(actor);

        upsert(SettingKey.AI_PROVIDER_MODE, request.mode().wireValue(), now, effectiveActor);
        if (request.mode() == AiProviderMode.OPENAI_COMPATIBLE) {
            upsert(SettingKey.AI_PROVIDER_ENDPOINT, normalizedEndpoint, now, effectiveActor);
            upsert(SettingKey.AI_PROVIDER_MODEL_ID, normalizedModelId, now, effectiveActor);
        }
        if (Boolean.TRUE.equals(request.clearApiKey())) {
            store.deleteByKey(SettingKey.AI_PROVIDER_API_KEY.key());
        } else {
            String normalizedKey = UpstreamAiClient.normalizeApiKey(request.apiKey());
            if (!normalizedKey.isEmpty()) {
                upsert(SettingKey.AI_PROVIDER_API_KEY, normalizedKey, now, effectiveActor);
            }
        }
        upsert(SettingKey.AI_PROVIDER_REASONING_EFFORT, normalizedEffort, now, effectiveActor);
        upsert(
                SettingKey.AI_PROVIDER_REQUIRE_CONFIRMATION,
                Boolean.toString(Boolean.TRUE.equals(request.requireConfirmation())),
                now,
                effectiveActor);

        return read();
    }

    @Transactional
    public AppSettingsView updateBranding(BrandingSettingsUpdate request, String actor) {
        if (request == null) {
            throw new FieldValidationException(
                    "branding payload is required",
                    Map.of("branding", "Branding payload is required"));
        }

        Map<String, String> fields = new LinkedHashMap<>();
        String companyName = trimToEmpty(request.companyName());
        if (companyName.length() > MAX_COMPANY_NAME) {
            fields.put("companyName", "Company name must be at most " + MAX_COMPANY_NAME + " characters");
        }
        String footerNote = trimToEmpty(request.footerNote());
        if (footerNote.length() > MAX_FOOTER_NOTE) {
            fields.put("footerNote", "Footer note must be at most " + MAX_FOOTER_NOTE + " characters");
        }
        String accentColor = normalizeAccentColor(request.accentColor(), fields);
        String logo = normalizeLogo(request.logo(), fields);
        if (!fields.isEmpty()) {
            throw new FieldValidationException(fields.values().iterator().next(), fields);
        }

        Instant now = Instant.now();
        String effectiveActor = normalizeActor(actor);
        upsert(SettingKey.REPORT_COMPANY_NAME, companyName, now, effectiveActor);
        upsert(SettingKey.REPORT_FOOTER_NOTE, footerNote, now, effectiveActor);
        upsert(SettingKey.REPORT_ACCENT_COLOR, accentColor, now, effectiveActor);
        if (logo == null) {
            // Keep the stored logo.
        } else if (logo.isEmpty()) {
            store.deleteByKey(SettingKey.REPORT_LOGO.key());
        } else {
            upsert(SettingKey.REPORT_LOGO, logo, now, effectiveActor);
        }
        return read();
    }

    private static String normalizeAccentColor(String raw, Map<String, String> fields) {
        if (raw == null || raw.isBlank()) {
            return SettingKey.REPORT_ACCENT_COLOR.defaultValue();
        }
        String trimmed = raw.trim();
        if (!ACCENT_COLOR.matcher(trimmed).matches()) {
            fields.put("accentColor", "Accent color must be a hex color such as #0f766e");
            return SettingKey.REPORT_ACCENT_COLOR.defaultValue();
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Returns {@code null} to keep, an empty string to clear, or the normalized data URI. */
    private static String normalizeLogo(String raw, Map<String, String> fields) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        int comma = trimmed.indexOf(',');
        String header = comma < 0 ? "" : trimmed.substring(0, comma);
        boolean supportedType = header.equals("data:image/png;base64")
                || header.equals("data:image/svg+xml;base64");
        if (!supportedType) {
            fields.put("logo", "Logo must be a base64 PNG or SVG data URI");
            return null;
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(trimmed.substring(comma + 1));
        } catch (IllegalArgumentException exception) {
            fields.put("logo", "Logo must be valid base64");
            return null;
        }
        if (decoded.length > MAX_LOGO_BYTES) {
            fields.put("logo", "Logo must be at most 256 KiB");
            return null;
        }
        return header + "," + Base64.getEncoder().encodeToString(decoded);
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    public static String normalizeAndValidateEndpoint(String rawEndpoint) {
        if (rawEndpoint == null || rawEndpoint.isBlank()) {
            throw new IllegalArgumentException("Endpoint URL is required");
        }
        String trimmed = stripTrailingSlashes(rawEndpoint.trim());
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(CHAT_COMPLETIONS_SUFFIX)) {
            trimmed = stripTrailingSlashes(
                    trimmed.substring(0, trimmed.length() - CHAT_COMPLETIONS_SUFFIX.length()));
        }
        URI parsed;
        try {
            parsed = URI.create(trimmed);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Endpoint must be a valid http(s) URL", exception);
        }
        String scheme = parsed.getScheme();
        String host = parsed.getHost();
        if (scheme == null
                || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || host == null
                || host.isBlank()) {
            throw new IllegalArgumentException("Endpoint must be a valid http(s) URL");
        }
        return trimmed;
    }

    private Map<String, AppSetting> loadByKey() {
        Map<String, AppSetting> byKey = new LinkedHashMap<>();
        for (AppSetting setting : store.listAll()) {
            if (setting != null && setting.settingKey != null) {
                byKey.put(setting.settingKey, setting);
            }
        }
        return byKey;
    }

    private static GeneralSettingsView readGeneral(Map<String, AppSetting> byKey) {
        String raw = valueOrDefault(byKey, SettingKey.SCAN_DEFAULT_SCANNERS);
        List<String> scanners = parseScanners(raw);
        if (scanners.isEmpty()) {
            scanners = parseScanners(SettingKey.SCAN_DEFAULT_SCANNERS.defaultValue());
        }
        return new GeneralSettingsView(scanners);
    }

    private static BrandingSettingsView readBranding(Map<String, AppSetting> byKey) {
        return new BrandingSettingsView(
                valueOrDefault(byKey, SettingKey.REPORT_COMPANY_NAME),
                valueOrDefault(byKey, SettingKey.REPORT_LOGO),
                valueOrDefault(byKey, SettingKey.REPORT_FOOTER_NOTE),
                valueOrDefault(byKey, SettingKey.REPORT_ACCENT_COLOR));
    }

    private static AiProviderSettingsView readAi(Map<String, AppSetting> byKey) {
        AiProviderMode mode = parseMode(valueOrDefault(byKey, SettingKey.AI_PROVIDER_MODE));
        String endpoint = valueOrDefault(byKey, SettingKey.AI_PROVIDER_ENDPOINT).trim();
        String endpointHost = extractHost(endpoint);
        String modelId = valueOrDefault(byKey, SettingKey.AI_PROVIDER_MODEL_ID).trim();
        String storedKey = valueOrDefault(byKey, SettingKey.AI_PROVIDER_API_KEY);
        boolean apiKeyConfigured = storedKey != null && !storedKey.isBlank();
        String effortRaw = valueOrDefault(byKey, SettingKey.AI_PROVIDER_REASONING_EFFORT).trim().toLowerCase(Locale.ROOT);
        String reasoningEffort = VALID_REASONING_EFFORTS.contains(effortRaw)
                ? effortRaw
                : SettingKey.AI_PROVIDER_REASONING_EFFORT.defaultValue();
        boolean requireConfirmation = Boolean.parseBoolean(
                valueOrDefault(byKey, SettingKey.AI_PROVIDER_REQUIRE_CONFIRMATION).trim());
        return new AiProviderSettingsView(
                mode,
                endpoint,
                endpointHost,
                modelId,
                apiKeyConfigured,
                reasoningEffort,
                requireConfirmation);
    }

    private void upsert(SettingKey key, String value, Instant updatedAt, String actor) {
        AppSetting setting = store.findByKey(key.key()).orElseGet(() -> {
            AppSetting created = new AppSetting();
            created.settingKey = key.key();
            return created;
        });
        setting.settingValue = value == null ? "" : value;
        setting.updatedAt = updatedAt;
        setting.updatedBy = actor;
        store.save(setting);
    }

    private static List<String> validateScanners(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new FieldValidationException(
                    "at least one scanner is required",
                    Map.of("defaultScanners", "At least one scanner is required"));
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String item : requested) {
            if (item == null || item.isBlank()) {
                continue;
            }
            String candidate = item.trim().toLowerCase(Locale.ROOT);
            if (!ScanJobService.SUPPORTED_SCANNERS.contains(candidate)) {
                throw new FieldValidationException(
                        "unsupported scanner: " + candidate,
                        Map.of("defaultScanners", "Unsupported scanner: " + candidate));
            }
            normalized.add(candidate);
        }
        if (normalized.isEmpty()) {
            throw new FieldValidationException(
                    "at least one scanner is required",
                    Map.of("defaultScanners", "At least one scanner is required"));
        }
        return List.copyOf(normalized);
    }

    private static String normalizeReasoningEffort(String rawEffort, Map<String, String> fields) {
        if (rawEffort == null || rawEffort.isBlank()) {
            return SettingKey.AI_PROVIDER_REASONING_EFFORT.defaultValue();
        }
        String normalized = rawEffort.trim().toLowerCase(Locale.ROOT);
        if (!VALID_REASONING_EFFORTS.contains(normalized)) {
            fields.put("reasoningEffort", "Reasoning effort must be low, medium, or high");
            return SettingKey.AI_PROVIDER_REASONING_EFFORT.defaultValue();
        }
        return normalized;
    }

    private static List<String> parseScanners(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String token : raw.split(",")) {
            String normalized = token.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty()
                    && ScanJobService.SUPPORTED_SCANNERS.contains(normalized)
                    && !result.contains(normalized)) {
                result.add(normalized);
            }
        }
        return List.copyOf(result);
    }

    private static AiProviderMode parseMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return AiProviderMode.NONE;
        }
        try {
            return AiProviderMode.fromWire(raw);
        } catch (IllegalArgumentException ignored) {
            return AiProviderMode.NONE;
        }
    }

    private static String valueOrDefault(Map<String, AppSetting> byKey, SettingKey key) {
        AppSetting stored = byKey.get(key.key());
        if (stored == null || stored.settingValue == null) {
            return key.defaultValue();
        }
        return stored.settingValue;
    }

    private static String extractHost(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return "";
        }
        try {
            String host = URI.create(endpoint).getHost();
            return host == null ? "" : host;
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private static String normalizeActor(String actor) {
        return actor == null || actor.isBlank() ? "system" : actor.trim();
    }
}
