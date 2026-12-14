package io.tidecheck.feature.codeanalysis.adapters.in;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.codeanalysis.application.CodeRepositoryService;
import io.tidecheck.feature.codeanalysis.application.RepoAiAuditService;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoriesMcpResult;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoryContextMcpResult;
import io.tidecheck.feature.codeanalysis.domain.RepoContextBundle;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Code repository listing and single-request whole-repo context tools for MCP clients. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeRepositoryTools extends AbstractMcpTools {

    private final CodeRepositoryService codeRepositoryService;
    private final RepoAiAuditService repoAiAuditService;

    @Tool(
            name = "list_code_repositories",
            description = "List registered Git code repositories and their latest Semgrep analysis summaries (never exposes credentials). Read-only.")
    ToolResponse listCodeRepositories(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () -> new CodeRepositoriesMcpResult(
                QuarkusTransaction.requiringNew().call(codeRepositoryService::list)));
    }

    @Tool(
            name = "get_code_repository_context",
            description = "Check out a code repository and return its complete packed source context, latest Semgrep findings, and optional linked container image SBOM/CVEs in a single payload for whole-repository long-context analysis (no chunking, no RAG). Read-only.")
    ToolResponse getCodeRepositoryContext(
            @ToolArg(description = "Code repository ID (UUID)") String codeRepositoryId,
            @ToolArg(
                    required = false,
                    description = "Optional tracked container image ID (UUID) to include its SBOM and active CVEs")
                    String imageId,
            @ToolArg(
                    required = false,
                    description = "Optional character cap override (clamped between 10000 and the configured server limit)")
                    Integer maxChars,
            McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () -> {
            UUID repoId = requireUuid(codeRepositoryId, "codeRepositoryId");
            UUID parsedImageId = parseOptionalUuid(imageId, "imageId");
            RepoContextBundle bundle =
                    repoAiAuditService.buildRepositoryBundle(repoId, parsedImageId, maxChars);
            return CodeRepositoryContextMcpResult.fromBundle(bundle);
        });
    }

    private static UUID requireUuid(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " is not a valid UUID: " + value, exception);
        }
    }

    private static UUID parseOptionalUuid(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " is not a valid UUID: " + value, exception);
        }
    }
}
