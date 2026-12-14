package io.tidecheck.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/** Typed SSE chunk emitted when converting a non-streaming completion response to SSE. */
@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatCompletionChunk(
        String id,
        String object,
        long created,
        String model,
        List<Choice> choices,
        ChatCompletionUsage usage) {

    @RegisterForReflection
    public record Choice(
            int index,
            ChatCompletionMessagePayload delta,
            @JsonProperty("finish_reason") String finishReason) {
    }
}
