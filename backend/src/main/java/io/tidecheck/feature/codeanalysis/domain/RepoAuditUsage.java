package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** Token accounting forwarded at the completion of a whole-repository AI deep audit. */
@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RepoAuditUsage(
        @JsonProperty("prompt_tokens") Integer promptTokens,
        @JsonProperty("completion_tokens") Integer completionTokens,
        @JsonProperty("total_tokens") Integer totalTokens) {
}
