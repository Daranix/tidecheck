package io.tidecheck.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.api.FindingResource;
import io.tidecheck.domain.Finding;
import io.tidecheck.settings.AiProviderMode;
import io.tidecheck.settings.SettingsService;
import io.tidecheck.triage.TriageService;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class FindingExplanationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void returns404ForUnknownFindingAnd409WhenDisabled() {
        SettingsService settings = mock(SettingsService.class);
        FindingExplanationService svc = new FindingExplanationService(
                settings,
                new UpstreamAiClient(),
                MAPPER,
                id -> Optional.empty());
        FindingResource resource = new FindingResource(mock(TriageService.class), svc);

        Response notFound = resource.explain(999L);
        assertEquals(404, notFound.getStatus());
        assertEquals(Map.of("error", "finding not found"), notFound.getEntity());

        Finding finding = sampleFinding(null);
        FindingExplanationService disabledSvc = new FindingExplanationService(
                settings,
                new UpstreamAiClient(),
                MAPPER,
                id -> Optional.of(new FindingExplanationService.FindingContext(finding, "nginx:1.25", "amd64")));
        when(settings.ai()).thenReturn(new SettingsService.AiProviderSettingsView(
                AiProviderMode.NONE, "", "", "", false, "medium", false));

        Response disabledResp = new FindingResource(mock(TriageService.class), disabledSvc).explain(42L);
        assertEquals(409, disabledResp.getStatus());
        assertEquals(Map.of("error", "ai provider is not configured"), disabledResp.getEntity());
    }

    @Test
    void promptIncludesDetailUnavailableAndForbidsInvention() {
        Finding withoutDetail = sampleFinding(null);
        String prompt = FindingExplanationService.buildUserPrompt(
                new FindingExplanationService.FindingContext(withoutDetail, "nginx:1.25", "amd64"));

        assertTrue(prompt.contains("image=nginx:1.25 (amd64)"));
        assertTrue(prompt.contains("scanner=trivy"));
        assertTrue(prompt.contains("vulnId=CVE-2023-1234"));
        assertTrue(prompt.contains("component=openssl@3.0.8"));
        assertTrue(prompt.contains("severity=HIGH"));
        assertTrue(prompt.contains("status=OPEN"));
        assertTrue(prompt.contains("detail=detail unavailable"));

        assertTrue(FindingExplanationService.SYSTEM_PROMPT.contains("Do not invent CVSS scores"));
        assertTrue(FindingExplanationService.SYSTEM_PROMPT.contains("say what is missing"));
        assertTrue(FindingExplanationService.SYSTEM_PROMPT.contains("under 250 words"));
    }

    @Test
    void streamsUpstreamDeltasAndLeavesFindingStatusUntouched() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] sse = ("data: {\"choices\":[{\"delta\":{\"content\":\"OpenSSL \"}}]}\n\n"
                        + "data: {\"choices\":[{\"delta\":{\"content\":\"buffer issue.\"}}]}\n\n"
                        + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, sse.length);
                exchange.getResponseBody().write(sse);
                exchange.close();
            });
            server.start();

            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            SettingsService settings = mock(SettingsService.class);
            when(settings.ai()).thenReturn(new SettingsService.AiProviderSettingsView(
                    AiProviderMode.OPENAI_COMPATIBLE,
                    endpoint,
                    "127.0.0.1",
                    "gpt-4o-mini",
                    true,
                    "medium",
                    false));
            when(settings.apiKey()).thenReturn("sk-explain-secret");

            Finding finding = sampleFinding(null);
            FindingExplanationService svc = new FindingExplanationService(
                    settings,
                    new UpstreamAiClient(),
                    MAPPER,
                    id -> Optional.of(new FindingExplanationService.FindingContext(finding, "nginx:1.25", "amd64")));
            FindingResource resource = new FindingResource(mock(TriageService.class), svc);

            Response response = resource.explain(42L);
            assertEquals(200, response.getStatus());
            assertTrue(response.getMediaType().toString().startsWith("text/plain"));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((StreamingOutput) response.getEntity()).write(out);
            assertEquals("OpenSSL buffer issue.", out.toString(StandardCharsets.UTF_8));
            assertEquals(Finding.Status.OPEN, finding.status);

            JsonNode sent = MAPPER.readTree(capturedBody.get());
            assertEquals("gpt-4o-mini", sent.get("model").asText());
            assertTrue(sent.get("stream").asBoolean());
            assertEquals("system", sent.get("messages").get(0).get("role").asText());
            assertEquals("user", sent.get("messages").get(1).get("role").asText());
            assertTrue(sent.get("messages").get(1).get("content").asText().contains("detail=detail unavailable"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void builtinModeGeneratesDeterministicPlainTextWithoutUpstreamCall() throws Exception {
        SettingsService settings = mock(SettingsService.class);
        when(settings.ai()).thenReturn(new SettingsService.AiProviderSettingsView(
                AiProviderMode.BUILTIN, "", "", "", false, "medium", false));

        Finding finding = sampleFinding(null);
        FindingExplanationService svc = new FindingExplanationService(
                settings,
                new UpstreamAiClient(),
                MAPPER,
                id -> Optional.of(new FindingExplanationService.FindingContext(finding, "nginx:1.25", "amd64")));
        FindingResource resource = new FindingResource(mock(TriageService.class), svc);

        Response response = resource.explain(42L);
        assertEquals(200, response.getStatus());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ((StreamingOutput) response.getEntity()).write(out);
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("CVE-2023-1234"));
        assertTrue(text.contains("openssl@3.0.8"));
        assertTrue(text.contains("Scanner detail is unavailable"));
        assertFalse(text.contains("#"));
        assertEquals(Finding.Status.OPEN, finding.status);
    }

    private static Finding sampleFinding(String detail) {
        Finding finding = new Finding();
        finding.id = 42L;
        finding.scanJobId = 7L;
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2023-1234";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.8";
        finding.detail = detail;
        finding.status = Finding.Status.OPEN;
        return finding;
    }
}
