package io.tidecheck.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.smallrye.common.annotation.Blocking;
import io.tidecheck.settings.AiProviderMode;
import io.tidecheck.settings.SettingsService;
import io.tidecheck.settings.SettingsService.AiProviderSettingsView;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Streaming SSE proxy for the AI chat assistant.
 * Enforces provider availability, server-side model pinning, body size cap, and API key injection.
 */
@Path("/api/ai/chat/completions")
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class AiProxyResource {

    static final int MAX_BODY_BYTES = 1_048_576;

    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;

    @POST
    @Blocking
    @Consumes(MediaType.APPLICATION_JSON)
    public Response proxyCompletions(InputStream bodyStream) {
        AiProviderSettingsView ai = settingsService.ai();
        if (ai.mode() != AiProviderMode.OPENAI_COMPATIBLE
                || ai.endpoint() == null
                || ai.endpoint().isBlank()
                || ai.modelId() == null
                || ai.modelId().isBlank()) {
            return errorResponse(Response.Status.CONFLICT, "ai provider is not configured");
        }

        byte[] rawBody;
        try {
            rawBody = readLimited(bodyStream, MAX_BODY_BYTES);
        } catch (BodyTooLargeException exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "request body exceeds 1 MiB limit");
        } catch (IOException exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "unable to read request body");
        }

        if (rawBody.length == 0) {
            return errorResponse(Response.Status.BAD_REQUEST, "request body is required");
        }

        String forwardedBody;
        try {
            JsonNode parsed = objectMapper.readTree(rawBody);
            if (!(parsed instanceof ObjectNode objectNode)) {
                return errorResponse(Response.Status.BAD_REQUEST, "request body must be a JSON object");
            }
            objectNode.put("model", ai.modelId());
            objectNode.put("stream", true);
            forwardedBody = objectMapper.writeValueAsString(objectNode);
        } catch (IOException exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "invalid JSON request body");
        }

        InputStream upstreamStream;
        try {
            upstreamStream = upstreamAiClient.streamChatCompletion(
                    ai.endpoint(), settingsService.apiKey(), forwardedBody);
        } catch (UpstreamAiClient.UpstreamException | IllegalArgumentException exception) {
            return errorResponse(Response.Status.BAD_GATEWAY, "ai provider request failed");
        }

        StreamingOutput output = out -> {
            try (InputStream in = upstreamStream) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    out.flush();
                }
            }
        };

        return Response.ok(output, "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("X-Accel-Buffering", "no")
                .build();
    }

    private static byte[] readLimited(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) {
            return new byte[0];
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int total = 0;
        int read;
        while ((read = stream.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new BodyTooLargeException();
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static Response errorResponse(Response.Status status, String message) {
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", message))
                .build();
    }

    private static final class BodyTooLargeException extends RuntimeException {
    }
}
