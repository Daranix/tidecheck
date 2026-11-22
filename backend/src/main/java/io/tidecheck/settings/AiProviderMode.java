package io.tidecheck.settings;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Supported runtime modes for the AI assistant and finding explanations. */
public enum AiProviderMode {
    NONE("none"),
    BUILTIN("builtin"),
    OPENAI_COMPATIBLE("openai-compatible");

    private final String wireValue;

    AiProviderMode(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static AiProviderMode fromWire(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (AiProviderMode candidate : values()) {
            if (candidate.wireValue.equals(normalized) || candidate.name().equalsIgnoreCase(normalized)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unsupported AI provider mode: " + value);
    }
}
