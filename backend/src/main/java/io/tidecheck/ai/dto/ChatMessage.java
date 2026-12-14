package io.tidecheck.ai.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** OpenAI-compatible chat message role and content. */
@RegisterForReflection
public record ChatMessage(String role, String content) {
}
