package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** SSE {@code error} event carrying a safe diagnostic message. */
@RegisterForReflection
public record RepoAuditErrorEvent(String error) implements RepoAuditStreamEvent {

    @Override
    @JsonIgnore
    public String eventName() {
        return "error";
    }
}
