package io.tidecheck.ai.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/** Typed OpenAI-compatible chat completions request body. */
@RegisterForReflection
public record ChatCompletionRequest(
        String model,
        boolean stream,
        List<ChatMessage> messages) {
}
