package io.tidecheck.ai;

import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.feature.triage.adapters.in.FindingResource;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.triage.application.TriageUseCase;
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
        FindingResource resource = new FindingResource(mock(TriageUseCase.class), svc);

        Response notFound = resource.explain(UUID.randomUUID());
        assertEquals(404, notFound.getStatus());
        assertEquals(Map.of("error", "finding not found"), notFound.getEntity());

        Finding finding = sampleFinding(null);
        FindingExplanationService disabledSvc = new FindingExplanationService(
                settings,
                new UpstreamAiClient(),
                MAPPER,
                id -> Optional.of(new FindingContext(finding, "nginx:1.25", "amd64")));
        when(settings.ai()).thenReturn(new AiProviderSettingsView(
                AiProviderMode.NONE, "", "", "", false, "medium", false));

        Response disabledResp = new FindingResource(mock(TriageUseCase.class), disabledSvc).explain(UUID.randomUUID());
        assertEquals(409, disabledResp.getStatus());
        assertEquals(Map.of("error", "ai provider is not configured"), disabledResp.getEntity());
    }

    @Test
    void promptIncludesDetailUnavailableAndForbidsInvention() {
        Finding withoutDetail = sampleFinding(null);
        String prompt = FindingExplanationService.buildUserPrompt(
                new FindingContext(withoutDetail, "nginx:1.25", "amd64"));

        assertTrue(prompt.contains("image=nginx:1.25 (amd64)"));
        assertTrue(prompt.contains("scanner=trivy"));
        assertTrue(prompt.contains("vulnId=CVE-2023-1234"));
        assertTrue(prompt.contains("component=openssl@3.0.8"));
        assertTrue(prompt.contains("severity=HIGH"));
        assertTrue(prompt.contains("triage=active"));
        assertTrue(prompt.contains("note=reviewed by the security team"));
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
            when(settings.ai()).thenReturn(new AiProviderSettingsView(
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
                    id -> Optional.of(new FindingContext(finding, "nginx:1.25", "amd64")));
            FindingResource resource = new FindingResource(mock(TriageUseCase.class), svc);

            Response response = resource.explain(UUID.randomUUID());
            assertEquals(200, response.getStatus());
            assertTrue(response.getMediaType().toString().startsWith("text/plain"));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((StreamingOutput) response.getEntity()).write(out);
            assertEquals("OpenSSL buffer issue.", out.toString(StandardCharsets.UTF_8));
            assertFalse(finding.ignored);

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

    private static Finding sampleFinding(String detail) {
        Finding finding = new Finding();
        finding.id = UUID.randomUUID();
        finding.scanJobId = UUID.randomUUID();
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2023-1234";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.8";
        finding.detail = detail;
        finding.ignored = false;
        finding.note = "reviewed by the security team";
        return finding;
    }
}
