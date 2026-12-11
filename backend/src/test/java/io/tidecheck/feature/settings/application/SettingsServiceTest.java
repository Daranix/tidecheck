package io.tidecheck.feature.settings.application;

import io.tidecheck.feature.settings.domain.AiProviderUpdate;
import io.tidecheck.feature.settings.domain.BrandingSettingsUpdate;
import io.tidecheck.feature.settings.domain.GeneralSettingsUpdate;
import io.tidecheck.feature.settings.domain.AppSettingsView;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.domain.ScanSettingsUpdate;
import io.tidecheck.feature.settings.ports.out.SettingsStore;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.api.FieldValidationException;
import io.tidecheck.feature.settings.adapters.in.SettingsResource;
import io.tidecheck.domain.AppSetting;
import jakarta.ws.rs.core.Response;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SettingsServiceTest {

    private InMemorySettingStore store;
    private SettingsService service;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        store = new InMemorySettingStore();
        service = new SettingsService(store, 5);
        objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    @Test
    void returnsCodeDefaultsWhenDatabaseIsEmpty() {
        AppSettingsView view = service.read();

        assertEquals(List.of("trivy", "grype"), view.general().defaultScanners());
        assertEquals(AiProviderMode.NONE, view.ai().mode());
        assertEquals("", view.ai().endpoint());
        assertEquals("", view.ai().endpointHost());
        assertEquals("", view.ai().modelId());
        assertFalse(view.ai().apiKeyConfigured());
        assertEquals("medium", view.ai().reasoningEffort());
        assertFalse(view.ai().requireConfirmation());
        assertFalse(view.capabilities().aiChat());
        assertFalse(view.capabilities().findingExplanation());
        assertNull(view.updatedBy());
        assertNull(view.updatedAt());
    }

    @Test
    void validatesGeneralScannersAndPersistsValidSelection() {
        FieldValidationException emptyErr = assertThrows(FieldValidationException.class, () ->
                service.updateGeneral(new GeneralSettingsUpdate(List.of()), "admin"));
        assertTrue(emptyErr.fields().containsKey("defaultScanners"));

        AppSettingsView saved = service.updateGeneral(
                new GeneralSettingsUpdate(List.of("Trivy", "dockle")), "admin");
        assertEquals(List.of("trivy", "dockle"), saved.general().defaultScanners());
        assertEquals("admin", saved.updatedBy());
        assertNotNull(saved.updatedAt());

        FieldValidationException unsupportedErr = assertThrows(FieldValidationException.class, () ->
                service.updateGeneral(new GeneralSettingsUpdate(List.of("nmap")), "admin"));
        assertTrue(unsupportedErr.fields().containsKey("defaultScanners"));
        assertEquals(List.of("trivy", "dockle"), service.general().defaultScanners());
    }

    @Test
    void validatesAiProviderModesNormalizesEndpointAndMasksKey() throws Exception {
        FieldValidationException badEndpoint = assertThrows(FieldValidationException.class, () ->
                service.updateAi(new AiProviderUpdate(
                        AiProviderMode.OPENAI_COMPATIBLE, "ftp://bad.example", "", null, false, "medium", false),
                        "admin"));
        assertTrue(badEndpoint.fields().containsKey("endpoint"));
        assertTrue(badEndpoint.fields().containsKey("modelId"));

        FieldValidationException badEffort = assertThrows(FieldValidationException.class, () ->
                service.updateAi(new AiProviderUpdate(
                        AiProviderMode.NONE, null, null, null, false, "extreme", false),
                        "admin"));
        assertTrue(badEffort.fields().containsKey("reasoningEffort"));

        assertThrows(IllegalArgumentException.class, () -> AiProviderMode.fromWire("builtin"));

        String secret = "sk-very-secret-test-key-987654";
        AppSettingsView configured = service.updateAi(
                new AiProviderUpdate(
                        AiProviderMode.OPENAI_COMPATIBLE,
                        "https://api.example.com/v1/chat/completions/",
                        "gpt-4o-mini",
                        secret,
                        false,
                        "high",
                        true),
                "admin");

        assertEquals(AiProviderMode.OPENAI_COMPATIBLE, configured.ai().mode());
        assertEquals("https://api.example.com/v1", configured.ai().endpoint());
        assertEquals("api.example.com", configured.ai().endpointHost());
        assertEquals("gpt-4o-mini", configured.ai().modelId());
        assertTrue(configured.ai().apiKeyConfigured());
        assertEquals("high", configured.ai().reasoningEffort());
        assertTrue(configured.ai().requireConfirmation());
        assertTrue(configured.capabilities().aiChat());
        assertTrue(configured.capabilities().findingExplanation());
        assertEquals(secret, service.apiKey());

        String json = objectMapper.writeValueAsString(configured);
        assertFalse(json.contains(secret));
        assertFalse(json.contains("\"apiKey\""));

        // Preserves stored key when apiKey is omitted
        AppSettingsView modelChanged = service.updateAi(
                new AiProviderUpdate(
                        AiProviderMode.OPENAI_COMPATIBLE,
                        "https://api.example.com/v1",
                        "gpt-4.1",
                        null,
                        false,
                        "low",
                        false),
                "admin");
        assertTrue(modelChanged.ai().apiKeyConfigured());
        assertEquals(secret, service.apiKey());

        // Switching to none preserves endpoint, model, and key and disables capabilities
        AppSettingsView disabled = service.updateAi(
                new AiProviderUpdate(
                        AiProviderMode.NONE, "", "", null, false, "medium", false),
                "admin");
        assertFalse(disabled.capabilities().aiChat());
        assertFalse(disabled.capabilities().findingExplanation());
        assertEquals("https://api.example.com/v1", disabled.ai().endpoint());
        assertEquals("gpt-4.1", disabled.ai().modelId());
        assertTrue(disabled.ai().apiKeyConfigured());

        // Clearing API key removes stored secret
        AppSettingsView cleared = service.updateAi(
                new AiProviderUpdate(
                        AiProviderMode.NONE, "", "", null, true, "medium", false),
                "admin");
        assertFalse(cleared.ai().apiKeyConfigured());
        assertEquals("", service.apiKey());
    }

    @Test
    void validatesAndPersistsReportBranding() {
        assertEquals("", service.read().branding().companyName());
        assertEquals("#0f766e", service.read().branding().accentColor());
        assertFalse(service.read().branding().logoConfigured());

        String logo = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});
        AppSettingsView saved = service.updateBranding(
                new BrandingSettingsUpdate(" Acme Security ", logo, " Confidential ", "#ABCDEF"), "admin");
        assertEquals("Acme Security", saved.branding().companyName());
        assertEquals("Confidential", saved.branding().footerNote());
        assertEquals("#abcdef", saved.branding().accentColor());
        assertTrue(saved.branding().logoConfigured());

        FieldValidationException badColor = assertThrows(FieldValidationException.class, () ->
                service.updateBranding(new BrandingSettingsUpdate("", null, "", "red"), "admin"));
        assertTrue(badColor.fields().containsKey("accentColor"));

        FieldValidationException badLogo = assertThrows(FieldValidationException.class, () ->
                service.updateBranding(
                        new BrandingSettingsUpdate("", "data:text/html;base64,YWJj", "", "#fff"), "admin"));
        assertTrue(badLogo.fields().containsKey("logo"));

        // null keeps the stored logo, a blank string clears it
        assertTrue(service.updateBranding(
                new BrandingSettingsUpdate("Acme", null, "", "#abcdef"), "admin")
                .branding().logoConfigured());
        assertFalse(service.updateBranding(
                new BrandingSettingsUpdate("Acme", "", "", "#abcdef"), "admin")
                .branding().logoConfigured());
    }

    @Test
    void testEndpointProbesModelsAndNeverLeaksKeyInError() throws Exception {
        String secret = "sk-probe-secret-value";
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/models", exchange -> {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                int code = ("Bearer " + secret).equals(auth) ? 200 : 401;
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(code, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();

            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            service.updateAi(new AiProviderUpdate(
                    AiProviderMode.OPENAI_COMPATIBLE, endpoint, "llama3", secret, false, "medium", false), "admin");

            SettingsResource resource = new SettingsResource(service, new UpstreamAiClient(), objectMapper);

            Response okResp = resource.testAi(new ByteArrayInputStream(new byte[0]));
            assertEquals(200, okResp.getStatus());
            UpstreamAiClient.ProbeResult okResult = (UpstreamAiClient.ProbeResult) okResp.getEntity();
            assertTrue(okResult.ok());
            assertNotNull(okResult.latencyMs());

            String wrongKeyJson = "{\"apiKey\":\"sk-wrong-key-999\"}";
            Response failResp = resource.testAi(
                    new ByteArrayInputStream(wrongKeyJson.getBytes(StandardCharsets.UTF_8)));
            assertEquals(200, failResp.getStatus());
            UpstreamAiClient.ProbeResult failResult = (UpstreamAiClient.ProbeResult) failResp.getEntity();
            assertFalse(failResult.ok());
            assertEquals("upstream returned 401", failResult.error());
            assertFalse(failResult.error().contains("sk-wrong-key-999"));
            assertFalse(failResult.error().contains(secret));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void scanConcurrencyFallsBackToTheEnvironmentDefaultWithoutAnOverride() {
        assertEquals(5, service.scanConcurrency());
        assertEquals(5, service.scanConcurrency());
    }

    @Test
    void storedScanConcurrencyOverridesTheEnvironmentDefault() {
        int effective = service.updateScanConcurrency(new ScanSettingsUpdate(2), "admin");

        assertEquals(2, effective);
        assertEquals(2, service.scanConcurrency());
    }

    @Test
    void rejectsScanConcurrencyOutsideTheSupportedRange() {
        FieldValidationException tooLow = assertThrows(FieldValidationException.class, () ->
                service.updateScanConcurrency(new ScanSettingsUpdate(0), "admin"));
        assertTrue(tooLow.fields().containsKey("maxConcurrentScans"));
        assertEquals(5, service.scanConcurrency());

        FieldValidationException tooHigh = assertThrows(FieldValidationException.class, () ->
                service.updateScanConcurrency(new ScanSettingsUpdate(33), "admin"));
        assertTrue(tooHigh.fields().containsKey("maxConcurrentScans"));

        FieldValidationException missing = assertThrows(FieldValidationException.class, () ->
                service.updateScanConcurrency(new ScanSettingsUpdate(null), "admin"));
        assertTrue(missing.fields().containsKey("maxConcurrentScans"));
        assertEquals(5, service.scanConcurrency());
    }

    @Test
    void ignoresAnUnparseableStoredConcurrency() {
        AppSetting corrupt = new AppSetting();
        corrupt.settingKey = "scan.maxConcurrentJobs";
        corrupt.settingValue = "not-a-number";
        store.save(corrupt);

        assertEquals(5, service.scanConcurrency());
    }

    static final class InMemorySettingStore implements SettingsStore {
        private final Map<String, AppSetting> rows = new LinkedHashMap<>();

        @Override
        public List<AppSetting> listAll() {
            return List.copyOf(rows.values());
        }

        @Override
        public Optional<AppSetting> findByKey(String key) {
            return Optional.ofNullable(rows.get(key));
        }

        @Override
        public void save(AppSetting setting) {
            rows.put(setting.settingKey, setting);
        }

        @Override
        public void deleteByKey(String key) {
            rows.remove(key);
        }
    }
}
