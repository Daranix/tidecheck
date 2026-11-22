package io.tidecheck.settings;

import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.api.FieldValidationException;
import io.tidecheck.domain.AppSetting;
import io.tidecheck.scan.ScanJobService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Owns persisted application settings backed by the closed {@link SettingKey} registry.
 * Secrets (such as {@link SettingKey#AI_PROVIDER_API_KEY}) are never returned in read models.
 */
@ApplicationScoped
public class SettingsService {

    private static final Set<String> VALID_REASONING_EFFORTS = Set.of("low", "medium", "high");
    private static final String CHAT_COMPLETIONS_SUFFIX = "/chat/completions";

    public record GeneralSettingsView(List<String> defaultScanners) {
    }

    public record AiProviderSettingsView(
            AiProviderMode mode,
            String endpoint,
            String endpointHost,
            String modelId,
            boolean apiKeyConfigured,
            String reasoningEffort,
            boolean requireConfirmation) {
    }

    public record CapabilitiesView(boolean aiChat, boolean findingExplanation) {
    }

    public record AppSettingsView(
            GeneralSettingsView general,
            AiProviderSettingsView ai,
            CapabilitiesView capabilities,
            String updatedBy,
            Instant updatedAt) {
    }

    public record GeneralSettingsUpdate(List<String> defaultScanners) {
    }

    public record AiProviderUpdate(
            AiProviderMode mode,
            String endpoint,
            String modelId,
            String apiKey,
            Boolean clearApiKey,
            String reasoningEffort,
            Boolean requireConfirmation) {
    }

    interface Store {
        List<AppSetting> listAll();

        Optional<AppSetting> findByKey(String key);

        void save(AppSetting setting);

        void deleteByKey(String key);
    }

    private final Store store;

    @Inject
    public SettingsService() {
        this(new PanacheStore());
    }

    SettingsService(Store store) {
        this.store = Objects.requireNonNull(store, "store must not be null");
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

    private static final class PanacheStore implements Store {
        @Override
        public List<AppSetting> listAll() {
            return AppSetting.listAll();
        }

        @Override
        public Optional<AppSetting> findByKey(String key) {
            return Optional.ofNullable(AppSetting.findById(key));
        }

        @Override
        public void save(AppSetting setting) {
            if (!setting.isPersistent()) {
                setting.persist();
            }
        }

        @Override
        public void deleteByKey(String key) {
            AppSetting.deleteById(key);
        }
    }
}
