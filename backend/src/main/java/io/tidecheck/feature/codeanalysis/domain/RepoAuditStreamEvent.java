package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** Typed SSE payload union emitted by the whole-repository AI deep audit endpoint. */
public sealed interface RepoAuditStreamEvent
        permits RepoAuditStatusEvent,
                RepoContextMeta,
                RepoAuditDeltaEvent,
                RepoAuditDoneEvent,
                RepoAuditErrorEvent {

    @JsonIgnore
    String eventName();
}
