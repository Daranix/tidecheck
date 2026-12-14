package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** SSE {@code status} event reporting the current phase of a whole-repository audit. */
@RegisterForReflection
public record RepoAuditStatusEvent(RepoAuditPhase phase) implements RepoAuditStreamEvent {

    @Override
    @JsonIgnore
    public String eventName() {
        return "status";
    }
}
