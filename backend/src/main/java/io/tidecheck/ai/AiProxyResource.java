package io.tidecheck.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.smallrye.common.annotation.Blocking;
import io.tidecheck.ai.dto.ChatCompletionChunk;
import io.tidecheck.ai.dto.ChatCompletionMessagePayload;
import io.tidecheck.ai.dto.ChatCompletionResponse;
import io.tidecheck.ai.dto.ProxyChatCompletionRequest;
import io.tidecheck.api.ErrorResponse;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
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
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.config.inject.ConfigProperty;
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

    static final int MAX_BODY_BYTES = 16_777_216;

    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;

    @ConfigProperty(name = "tidecheck.ai.max-body-bytes", defaultValue = "16777216")
    private final int maxBodyBytes;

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
            rawBody = readLimited(bodyStream, effectiveMaxBodyBytes());
        } catch (BodyTooLargeException exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "request body exceeds limit");
        } catch (IOException exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "unable to read request body");
        }

        if (rawBody.length == 0) {
            return errorResponse(Response.Status.BAD_REQUEST, "request body is required");
        }

        String forwardedBody;
        try {
            ProxyChatCompletionRequest parsed =
                    objectMapper.readValue(rawBody, ProxyChatCompletionRequest.class);
            if (parsed == null) {
                return errorResponse(Response.Status.BAD_REQUEST, "request body must be a JSON object");
            }
            parsed.setModel(ai.modelId());
            parsed.setStream(true);
            forwardedBody = objectMapper.writeValueAsString(parsed);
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
        ChatCompletionResponse root = objectMapper.readValue(jsonBody, ChatCompletionResponse.class);
        if (root == null || root.choices() == null) {
            out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            return;
        }

        String id = root.id() != null ? root.id() : "chatcmpl-proxy";
        long created = root.created() != null ? root.created() : Instant.now().getEpochSecond();
        String model = root.model() != null ? root.model() : pinnedModel;

        List<ChatCompletionChunk.Choice> deltaChoices = new ArrayList<>(root.choices().size());
        List<ChatCompletionChunk.Choice> finishChoices = new ArrayList<>(root.choices().size());

        for (ChatCompletionResponse.Choice choice : root.choices()) {
            ChatCompletionMessagePayload deltaPayload = choice.message() != null
                    ? choice.message()
                    : ChatCompletionMessagePayload.empty();
            deltaChoices.add(new ChatCompletionChunk.Choice(choice.index(), deltaPayload, null));

            String finishReason = choice.finishReason() != null ? choice.finishReason() : "stop";
            finishChoices.add(new ChatCompletionChunk.Choice(
                    choice.index(), ChatCompletionMessagePayload.empty(), finishReason));
        }

        ChatCompletionChunk deltaChunk = new ChatCompletionChunk(
                id, "chat.completion.chunk", created, model, List.copyOf(deltaChoices), null);
        ChatCompletionChunk finishChunk = new ChatCompletionChunk(
                id, "chat.completion.chunk", created, model, List.copyOf(finishChoices), root.usage());

        out.write(("data: " + objectMapper.writeValueAsString(deltaChunk) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(("data: " + objectMapper.writeValueAsString(finishChunk) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private int effectiveMaxBodyBytes() {
        return maxBodyBytes <= 0 ? MAX_BODY_BYTES : maxBodyBytes;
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
                .entity(ErrorResponse.of(message))
                .build();
    }

    private static final class BodyTooLargeException extends RuntimeException {
    }
}
