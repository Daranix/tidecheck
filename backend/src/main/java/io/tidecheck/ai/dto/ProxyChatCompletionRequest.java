package io.tidecheck.ai.dto;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Pass-through chat completion request forwarded by {@code AiProxyResource}.
 * Keeps arbitrary OpenAI fields while forcing server-pinned {@code model} and {@code stream}.
 */
@RegisterForReflection
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class ProxyChatCompletionRequest {

    private String model;
    private boolean stream;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Map<String, Object> properties = new LinkedHashMap<>();

    @JsonAnySetter
    public void putProperty(String name, Object value) {
        if (!"model".equals(name) && !"stream".equals(name)) {
            properties.put(name, value);
        }
    }

    @JsonAnyGetter
    public Map<String, Object> getProperties() {
        return properties;
    }
}
