package io.tidecheck.feature.codeanalysis.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.ai.AiNotConfiguredException;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.ai.dto.ChatCompletionRequest;
import io.tidecheck.api.ErrorResponse;
import io.tidecheck.feature.codeanalysis.adapters.in.CodeRepositoryResource;
import io.tidecheck.feature.codeanalysis.application.RepoAiAuditService.AuditDataLookup;
import io.tidecheck.feature.codeanalysis.application.RepoAiAuditService.AuditSnapshot;
import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.LinkedImageContext;
import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.SemgrepFindingSummary;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoryNotFoundException;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditRequest;
import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.codeanalysis.ports.out.SourceCheckoutPort;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoAiAuditServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path checkoutDir;

    @Test
    void rejectsUnconfiguredAiMissingRepoInvalidFocusAndOversizedInstructions() {
        UUID repoId = UUID.randomUUID();
        SourceCheckoutPort checkout = mock(SourceCheckoutPort.class);
        SettingsService settings = mock(SettingsService.class);
        when(settings.ai()).thenReturn(new AiProviderSettingsView(
                AiProviderMode.NONE, "", "", "", false, "medium", false));

        AuditDataLookup missingLookup = (id, imgId) -> {
            throw new CodeRepositoryNotFoundException("Code repository not found: " + id);
        };
        RepoAiAuditService service = new RepoAiAuditService(
                checkout,
                settings,
                new UpstreamAiClient(),
                MAPPER,
                RepoContextPacker.DEFAULT_MAX_CHARS,
                missingLookup);

        assertThrows(
                AiNotConfiguredException.class,
                () -> service.prepareAudit(repoId, new RepoAuditRequest(null, "SECURITY_AUDIT", null)));

        when(settings.ai()).thenReturn(new AiProviderSettingsView(
                AiProviderMode.OPENAI_COMPATIBLE,
                "https://api.subq.ai/v1",
                "api.subq.ai",
                "subq-savant-latest",
                true,
                "high",
                false));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.prepareAudit(repoId, new RepoAuditRequest(null, "NO_SUCH_FOCUS", null)));

        String tooLong = "x".repeat(RepoAiAuditService.MAX_CUSTOM_INSTRUCTIONS_CHARS + 1);
        assertThrows(
                IllegalArgumentException.class,
                () -> service.prepareAudit(repoId, new RepoAuditRequest(null, "AUTH_FLOWS", tooLong)));

        assertThrows(
                CodeRepositoryNotFoundException.class,
                () -> service.prepareAudit(repoId, new RepoAuditRequest(null, "SECURITY_AUDIT", null)));
    }

    @Test
    void streamsContextMetadataDeltasUsageAndClosesCheckoutBeforeUpstreamCall() throws Exception {
        Files.createDirectories(checkoutDir.resolve("src"));
        Files.writeString(
                checkoutDir.resolve("src/Controller.java"),
                "public class Controller { void admin() {} }\n",
                StandardCharsets.UTF_8);

        String gitSecret = "glpat-super-secret-git-token";
        String aiSecret = "sk-subq-super-secret-key";
        UUID repoId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();

        AtomicBoolean closedBeforeUpstreamRequest = new AtomicBoolean(false);
        AtomicBoolean checkoutClosed = new AtomicBoolean(false);
        AtomicReference<String> seenModel = new AtomicReference<>();
        AtomicReference<String> seenPrompt = new AtomicReference<>();

        SourceCheckoutPort checkoutPort = (url, branch, credential) -> new Checkout() {
            @Override
            public Path directory() {
                return checkoutDir;
            }

            @Override
            public String commit() {
                return "deadbeef1234";
            }

            @Override
            public void close() {
                checkoutClosed.set(true);
            }
        };

        AuditDataLookup lookup = (id, imgId) -> new AuditSnapshot(
                "payments-api",
                "https://github.com/acme/payments.git",
                "main",
                gitSecret,
                List.of(new SemgrepFindingSummary(
                        "java.spring.security.unrestricted",
                        "CRITICAL",
                        "src/Controller.java",
                        1,
                        1,
                        "Unauthenticated admin endpoint")),
                new LinkedImageContext(
                        "ghcr.io/acme/payments:2.0",
                        List.of("spring-boot@3.4.0 (java-archive)"),
                        List.of("[HIGH] CVE-2026-4444 in spring-boot@3.4.0 via grype")));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                closedBeforeUpstreamRequest.set(checkoutClosed.get());
                String reqJson = new String(
                        exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                ChatCompletionRequest sent = MAPPER.readValue(reqJson, ChatCompletionRequest.class);
                seenModel.set(sent.model());
                seenPrompt.set(sent.messages().get(1).content());

                String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"## Audit\\n\"}}]}\n\n"
                        + "data: {\"choices\":[{\"delta\":{\"content\":\"Found issue at `src/Controller.java:1`.\"}}],"
                        + "\"usage\":{\"prompt_tokens\":412,\"completion_tokens\":18,\"total_tokens\":430}}\n\n"
                        + "data: [DONE]\n\n";
                byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();

            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            SettingsService settings = mock(SettingsService.class);
            when(settings.ai()).thenReturn(new AiProviderSettingsView(
                    AiProviderMode.OPENAI_COMPATIBLE,
                    endpoint,
                    "127.0.0.1",
                    "subq-savant-latest",
                    true,
                    "high",
                    false));
            when(settings.apiKey()).thenReturn(aiSecret);

            RepoAiAuditService service = new RepoAiAuditService(
                    checkoutPort,
                    settings,
                    new UpstreamAiClient(),
                    MAPPER,
                    RepoContextPacker.DEFAULT_MAX_CHARS,
                    lookup);

            StreamingOutput stream = service.prepareAudit(
                    repoId, new RepoAuditRequest(imageId, "AUTH_FLOWS", "Verify admin routes"));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            stream.write(out);
            String sseOutput = out.toString(StandardCharsets.UTF_8);

            assertTrue(closedBeforeUpstreamRequest.get(),
                    "Temporary checkout must close before upstream AI request begins");
            assertEquals("subq-savant-latest", seenModel.get());
            assertTrue(seenPrompt.get().contains("Controller.java"));
            assertTrue(seenPrompt.get().contains("CVE-2026-4444"));
            assertFalse(seenPrompt.get().contains(gitSecret));
            assertFalse(seenPrompt.get().contains(aiSecret));

            assertTrue(sseOutput.contains("event: status\ndata: {\"phase\":\"checkout\"}"));
            assertTrue(sseOutput.contains("event: context\n"));
            assertTrue(sseOutput.contains("\"chunks\":0"));
            assertTrue(sseOutput.contains("\"ragUsed\":false"));
            assertTrue(sseOutput.contains("\"modelId\":\"subq-savant-latest\""));
            assertTrue(sseOutput.contains("\"focus\":\"AUTH_FLOWS\""));
            assertTrue(sseOutput.contains("event: status\ndata: {\"phase\":\"streaming\"}"));
            assertTrue(sseOutput.contains("event: delta\ndata: {\"text\":\"## Audit\\n\"}"));
            assertTrue(sseOutput.contains("Found issue at `src/Controller.java:1`."));
            assertTrue(sseOutput.contains("event: done\ndata: {\"usage\":{\"prompt_tokens\":412"));
            assertFalse(sseOutput.contains(gitSecret));
            assertFalse(sseOutput.contains(aiSecret));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void mapsResourceStatusCodesForAiAuditEndpoint() {
        UUID repoId = UUID.randomUUID();
        CodeRepositoryService repoService = mock(CodeRepositoryService.class);
        CodeAnalysisService analysisService = mock(CodeAnalysisService.class);
        RepoAiAuditService auditService = mock(RepoAiAuditService.class);

        CodeRepositoryResource resource =
                new CodeRepositoryResource(repoService, analysisService, auditService);

        when(auditService.prepareAudit(repoId, null)).thenThrow(new AiNotConfiguredException());
        Response unconfigured = resource.aiAudit(repoId, null);
        assertEquals(409, unconfigured.getStatus());
        assertEquals(ErrorResponse.of("ai provider is not configured"), unconfigured.getEntity());

        RepoAuditRequest badFocus = new RepoAuditRequest(null, "BAD", null);
        when(auditService.prepareAudit(repoId, badFocus))
                .thenThrow(new IllegalArgumentException("Unknown audit focus: BAD"));
        Response badReq = resource.aiAudit(repoId, badFocus);
        assertEquals(400, badReq.getStatus());
        assertEquals(ErrorResponse.of("Unknown audit focus: BAD"), badReq.getEntity());

        RepoAuditRequest missing = new RepoAuditRequest(null, "SECURITY_AUDIT", null);
        when(auditService.prepareAudit(repoId, missing))
                .thenThrow(new CodeRepositoryNotFoundException("Code repository not found"));
        Response notFound = resource.aiAudit(repoId, missing);
        assertEquals(404, notFound.getStatus());
        assertEquals(ErrorResponse.of("Code repository not found"), notFound.getEntity());

        RepoAuditRequest valid = new RepoAuditRequest(null, "REMEDIATION_PATCHES", null);
        StreamingOutput okStream = out -> out.write("event: done\ndata: {}\n\n".getBytes(StandardCharsets.UTF_8));
        when(auditService.prepareAudit(repoId, valid)).thenReturn(okStream);
        Response ok = resource.aiAudit(repoId, valid);
        assertEquals(200, ok.getStatus());
        assertEquals("text/event-stream", ok.getMediaType().toString());
        assertEquals("no", ok.getHeaderString("X-Accel-Buffering"));
    }
}
