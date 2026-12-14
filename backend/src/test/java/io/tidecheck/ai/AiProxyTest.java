package io.tidecheck.ai;

import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.tidecheck.ai.dto.ChatCompletionRequest;
import io.tidecheck.api.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.application.SettingsService;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class AiProxyTest {

    @Test
    void allowsMultiMegabytePromptWithDefaultLimitAndEnforcesConfiguredCap() throws Exception {
        AtomicInteger receivedBytes = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                byte[] reqBytes = exchange.getRequestBody().readAllBytes();
                receivedBytes.set(reqBytes.length);
                byte[] sse = ("data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\n"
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
                    "subq-savant-latest",
                    true,
                    "high",
                    false));
            when(settings.apiKey()).thenReturn("sk-test");

            String largePrompt = "a".repeat(1_572_864);
            String payload = "{\"messages\":[{\"role\":\"user\",\"content\":\"" + largePrompt + "\"}]}";

            AiProxyResource defaultProxy = new AiProxyResource(settings, new UpstreamAiClient(), MAPPER, AiProxyResource.MAX_BODY_BYTES);
            Response okResponse = defaultProxy.proxyCompletions(
                    new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8)));
            assertEquals(200, okResponse.getStatus());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((StreamingOutput) okResponse.getEntity()).write(out);
            assertTrue(out.toString(StandardCharsets.UTF_8).contains("\"content\":\"ok\""));
            assertTrue(receivedBytes.get() > 1_500_000);

            AiProxyResource cappedProxy = new AiProxyResource(settings, new UpstreamAiClient(), MAPPER, 1024);
            Response rejected = cappedProxy.proxyCompletions(
                    new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8)));
            assertEquals(400, rejected.getStatus());
            assertEquals(ErrorResponse.of("request body exceeds limit"), rejected.getEntity());
        } finally {
            server.stop(0);
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void returns409WhenProviderModeIsNone() {
        SettingsService settings = mock(SettingsService.class);
        UpstreamAiClient client = mock(UpstreamAiClient.class);
        AiProxyResource proxy = new AiProxyResource(settings, client, MAPPER, AiProxyResource.MAX_BODY_BYTES);

        when(settings.ai()).thenReturn(new AiProviderSettingsView(
                AiProviderMode.NONE, "", "", "", false, "medium", false));
        Response response = proxy.proxyCompletions(
                new ByteArrayInputStream("{\"messages\":[]}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(409, response.getStatus());
        assertEquals(ErrorResponse.of("ai provider is not configured"), response.getEntity());
    }

    @Test
    void pinsModelForcesStreamInjectsServerKeyAndStreamsSse() throws Exception {
        String serverKey = "sk-server-only-secret";
        AtomicReference<String> seenAuth = new AtomicReference<>();
        AtomicReference<String> seenBody = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                calls.incrementAndGet();
                seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] sse = ("data: {\"choices\":[{\"delta\":{\"content\":\"hello\"}}]}\n\n"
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
            when(settings.apiKey()).thenReturn(serverKey);

            AiProxyResource proxy = new AiProxyResource(settings, new UpstreamAiClient(), MAPPER, AiProxyResource.MAX_BODY_BYTES);
            String clientPayload = "{\"model\":\"gpt-4o\",\"stream\":false,\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}";
            Response response = proxy.proxyCompletions(
                    new ByteArrayInputStream(clientPayload.getBytes(StandardCharsets.UTF_8)));

            assertEquals(200, response.getStatus());
            assertEquals("text/event-stream", response.getMediaType().toString());
            assertEquals("no-cache", response.getHeaderString("Cache-Control"));
            assertEquals("no", response.getHeaderString("X-Accel-Buffering"));
            assertEquals(1, calls.get());
            assertEquals("Bearer " + serverKey, seenAuth.get());

            ChatCompletionRequest forwarded = MAPPER.readValue(seenBody.get(), ChatCompletionRequest.class);
            assertEquals("gpt-4o-mini", forwarded.model());
            assertTrue(forwarded.stream());

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((StreamingOutput) response.getEntity()).write(out);
            String body = out.toString(StandardCharsets.UTF_8);
            assertTrue(body.contains("\"content\":\"hello\""));
            assertTrue(body.contains("[DONE]"));
            assertFalse(body.contains(serverKey));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsOversizedOrMalformedBodiesAndMapsPreStreamFailureTo502() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                byte[] msg = "upstream secret detail".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(401, msg.length);
                exchange.getResponseBody().write(msg);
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
            when(settings.apiKey()).thenReturn("sk-secret");

            AiProxyResource proxy = new AiProxyResource(settings, new UpstreamAiClient(), MAPPER, AiProxyResource.MAX_BODY_BYTES);

            Response empty = proxy.proxyCompletions(new ByteArrayInputStream(new byte[0]));
            assertEquals(400, empty.getStatus());

            Response tooLarge = proxy.proxyCompletions(
                    new ByteArrayInputStream(new byte[AiProxyResource.MAX_BODY_BYTES + 1]));
            assertEquals(400, tooLarge.getStatus());

            Response invalidJson = proxy.proxyCompletions(
                    new ByteArrayInputStream("not-json".getBytes(StandardCharsets.UTF_8)));
            assertEquals(400, invalidJson.getStatus());

            Response upstreamFail = proxy.proxyCompletions(
                    new ByteArrayInputStream("{\"messages\":[]}".getBytes(StandardCharsets.UTF_8)));
            assertEquals(502, upstreamFail.getStatus());
            assertEquals(ErrorResponse.of("ai provider request failed"), upstreamFail.getEntity());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void convertsNonSseJsonResponseToSseAndNormalizesBearerKey() throws Exception {
        AtomicReference<String> seenAuth = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/chat/completions", exchange -> {
                seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] json = ("{\"id\":\"cmpl-1\",\"object\":\"chat.completion\",\"created\":42,"
                        + "\"model\":\"gpt-4o-mini\",\"choices\":[{\"index\":0,"
                        + "\"message\":{\"role\":\"assistant\",\"content\":\"Converted SSE\"},"
                        + "\"finish_reason\":\"stop\"}]}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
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
            when(settings.apiKey()).thenReturn("Bearer sk-pasted-with-prefix");

            AiProxyResource proxy = new AiProxyResource(settings, new UpstreamAiClient(), MAPPER, AiProxyResource.MAX_BODY_BYTES);
            Response response = proxy.proxyCompletions(
                    new ByteArrayInputStream("{\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}".getBytes(StandardCharsets.UTF_8)));

            assertEquals(200, response.getStatus());
            assertEquals("text/event-stream", response.getMediaType().toString());
            assertEquals("Bearer sk-pasted-with-prefix", seenAuth.get());

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ((StreamingOutput) response.getEntity()).write(out);
            String body = out.toString(StandardCharsets.UTF_8);
            assertTrue(body.contains("\"object\":\"chat.completion.chunk\""));
            assertTrue(body.contains("\"content\":\"Converted SSE\""));
            assertTrue(body.contains("\"finish_reason\":\"stop\""));
            assertTrue(body.endsWith("data: [DONE]\n\n"));
        } finally {
            server.stop(0);
        }
    }
}
