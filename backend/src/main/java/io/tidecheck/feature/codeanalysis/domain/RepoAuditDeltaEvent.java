package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** SSE {@code delta} event carrying streamed Markdown text. */
@RegisterForReflection
public record RepoAuditDeltaEvent(String text) implements RepoAuditStreamEvent {

    @Override
    @JsonIgnore
    public String eventName() {
        return "delta";
    }
}
