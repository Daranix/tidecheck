package io.tidecheck.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.smallrye.common.annotation.Blocking;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.application.SettingsService.AiProviderSettingsView;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * Streaming SSE proxy for the AI chat assistant.
 * Enforces provider availability, server-side model pinning, body size cap, and API key injection.
 */
@Path("/api/ai/chat/completions")
@Tag(name = "AI Proxy")
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class AiProxyResource {

    static final int MAX_BODY_BYTES = 1_048_576;

    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;

    @POST
    @Blocking
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @Operation(summary = "Proxy chat completions SSE stream to configured AI provider")
    @APIResponse(responseCode = "200", description = "AI chat completion SSE stream", content = @Content(mediaType = MediaType.SERVER_SENT_EVENTS))
    @APIResponse(responseCode = "400", description = "Invalid chat request")
    @APIResponse(responseCode = "409", description = "AI provider is not configured")
    @APIResponse(responseCode = "502", description = "AI provider request failed")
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

        StreamingOutput output = out -> writeSseStream(upstreamStream, out, objectMapper, ai.modelId());

        return Response.ok(output, MediaType.SERVER_SENT_EVENTS)
                .header("Cache-Control", "no-cache")
                .header("Connection", "keep-alive")
                .header("X-Accel-Buffering", "no")
                .build();
    }

    static void writeSseStream(
            InputStream upstreamStream,
            OutputStream out,
            ObjectMapper objectMapper,
            String pinnedModel) throws IOException {
        boolean seenSse = false;
        boolean seenDone = false;
        boolean lastLineBlank = true;
        StringBuilder nonSseBody = null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(upstreamStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!seenSse && nonSseBody == null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    if (isSseLine(line)) {
                        seenSse = true;
                    } else {
                        nonSseBody = new StringBuilder(line).append('\n');
                        continue;
                    }
                }

                if (seenSse) {
                    String trimmed = line.trim();
                    if ("data: [DONE]".equals(trimmed) || "data:[DONE]".equals(trimmed)) {
                        seenDone = true;
                    }
                    out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    lastLineBlank = trimmed.isEmpty();
                    if (lastLineBlank || line.startsWith("data:")) {
                        out.flush();
                    }
                } else {
                    nonSseBody.append(line).append('\n');
                }
            }
        }

        if (seenSse) {
            if (!seenDone) {
                if (!lastLineBlank) {
                    out.write('\n');
                }
                out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            }
            out.flush();
            return;
        }

        if (nonSseBody != null && !nonSseBody.isEmpty()) {
            writeConvertedCompletionAsSse(nonSseBody.toString(), out, objectMapper, pinnedModel);
        }
    }

    private static boolean isSseLine(String line) {
        return line.startsWith("data:")
                || line.startsWith("event:")
                || line.startsWith("id:")
                || line.startsWith("retry:")
                || line.startsWith(":");
    }

    private static void writeConvertedCompletionAsSse(
            String jsonBody,
            OutputStream out,
            ObjectMapper objectMapper,
            String pinnedModel) throws IOException {
        JsonNode root = objectMapper.readTree(jsonBody);
        if (root == null || !root.isObject() || !root.path("choices").isArray()) {
            out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            return;
        }

        String id = root.path("id").asText("chatcmpl-proxy");
        long created = root.path("created").asLong(Instant.now().getEpochSecond());
        String model = root.path("model").asText(pinnedModel);

        ArrayNode deltaChoices = objectMapper.createArrayNode();
        ArrayNode finishChoices = objectMapper.createArrayNode();

        for (JsonNode choice : root.path("choices")) {
            int index = choice.path("index").asInt(0);

            ObjectNode deltaChoice = objectMapper.createObjectNode();
            deltaChoice.put("index", index);
            JsonNode messageNode = choice.get("message");
            deltaChoice.set("delta", messageNode != null && messageNode.isObject()
                    ? messageNode.deepCopy()
                    : objectMapper.createObjectNode());
            deltaChoice.putNull("finish_reason");
            deltaChoices.add(deltaChoice);

            ObjectNode finishChoice = objectMapper.createObjectNode();
            finishChoice.put("index", index);
            finishChoice.set("delta", objectMapper.createObjectNode());
            JsonNode finishReason = choice.get("finish_reason");
            finishChoice.put("finish_reason", finishReason != null && finishReason.isTextual()
                    ? finishReason.asText()
                    : "stop");
            finishChoices.add(finishChoice);
        }

        ObjectNode deltaChunk = objectMapper.createObjectNode();
        deltaChunk.put("id", id);
        deltaChunk.put("object", "chat.completion.chunk");
        deltaChunk.put("created", created);
        deltaChunk.put("model", model);
        deltaChunk.set("choices", deltaChoices);

        ObjectNode finishChunk = objectMapper.createObjectNode();
        finishChunk.put("id", id);
        finishChunk.put("object", "chat.completion.chunk");
        finishChunk.put("created", created);
        finishChunk.put("model", model);
        finishChunk.set("choices", finishChoices);
        if (root.has("usage") && root.get("usage").isObject()) {
            finishChunk.set("usage", root.get("usage").deepCopy());
        }

        out.write(("data: " + objectMapper.writeValueAsString(deltaChunk) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(("data: " + objectMapper.writeValueAsString(finishChunk) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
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
