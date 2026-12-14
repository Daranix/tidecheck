package io.tidecheck.feature.codeanalysis.domain;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/** Typed MCP response payload for {@code list_code_repositories}. */
@RegisterForReflection
public record CodeRepositoriesMcpResult(List<CodeRepositoryView> repositories) {

    public CodeRepositoriesMcpResult {
        repositories = repositories == null ? List.of() : List.copyOf(repositories);
    }
}
