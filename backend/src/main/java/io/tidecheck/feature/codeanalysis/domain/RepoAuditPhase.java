package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonValue;
import io.quarkus.runtime.annotations.RegisterForReflection;
import lombok.RequiredArgsConstructor;

/** Execution phases emitted during a whole-repository AI deep audit stream. */
@RegisterForReflection
@RequiredArgsConstructor
public enum RepoAuditPhase {
    CHECKOUT("checkout"),
    STREAMING("streaming");

    private final String wireValue;

    @JsonValue
    public String wireValue() {
        return wireValue;
    }
}
