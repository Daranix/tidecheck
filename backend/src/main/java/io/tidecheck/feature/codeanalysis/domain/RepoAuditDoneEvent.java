package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** SSE {@code done} event carrying final upstream token usage when reported. */
@RegisterForReflection
public record RepoAuditDoneEvent(RepoAuditUsage usage) implements RepoAuditStreamEvent {

    @Override
    @JsonIgnore
    public String eventName() {
        return "done";
    }
}
