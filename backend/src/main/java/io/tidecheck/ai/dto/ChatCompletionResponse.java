package io.tidecheck.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/** Typed OpenAI-compatible chat completion or SSE chunk payload. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatCompletionResponse(
        String id,
        Long created,
        String model,
        List<Choice> choices,
        ChatCompletionUsage usage) {

    @RegisterForReflection
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(
            int index,
            ChatCompletionMessagePayload delta,
            ChatCompletionMessagePayload message,
            @JsonProperty("finish_reason") String finishReason) {
    }

    public String firstDeltaContent() {
        if (choices == null || choices.isEmpty()) {
            return null;
        }
        ChatCompletionMessagePayload delta = choices.getFirst().delta();
        return delta == null ? null : delta.getContent();
    }

    public String firstMessageContent() {
        if (choices == null || choices.isEmpty()) {
            return null;
        }
        ChatCompletionMessagePayload message = choices.getFirst().message();
        return message == null ? null : message.getContent();
    }
}
