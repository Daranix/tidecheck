package io.tidecheck.feature.codeanalysis.domain;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.UUID;

/** Request body for starting a whole-repository AI deep audit. */
@RegisterForReflection
public record RepoAuditRequest(
        UUID imageId,
        String focus,
        String customInstructions) {
}
