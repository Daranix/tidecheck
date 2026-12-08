package io.tidecheck.feature.mcp.application;

import io.tidecheck.feature.mcp.domain.McpIdentity;
import io.tidecheck.feature.mcp.domain.ProgressEvent;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.ToolCallException;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.mcp.application.McpIdentityRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/**
 * Shared MCP concerns: the caller identity resolved by {@link io.tidecheck.feature.mcp.adapters.in.McpAuthFilter},
 * per-tool scope enforcement and the progress sink. Tool classes keep their own domain logic.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class McpToolSupport {

    private final McpIdentityRegistry identities;

    public void require(McpConnection connection, ApiScope scope) {
        McpIdentity identity = identity(connection);
        if (identity != null && identity.apiKey() && !identity.scopes().contains(scope.value())) {
            throw new ToolCallException("Missing scope: " + scope.value());
        }
    }

    public String actor(McpConnection connection) {
        McpIdentity identity = identity(connection);
        return identity == null ? "mcp" : identity.actor();
    }

    public Consumer<ProgressEvent> progress(Progress progress) {
        return event -> {
            if (progress != null && progress.token().isPresent()) {
                progress.notificationBuilder()
                        .setProgress(event.progress())
                        .setTotal(event.total())
                        .setMessage(event.message())
                        .build()
                        .sendAndForget();
            }
        };
    }

    public static String errorMessage(Exception exception) {
        return exception.getMessage() == null || exception.getMessage().isBlank()
                ? exception.getClass().getSimpleName()
                : exception.getMessage();
    }

    private McpIdentity identity(McpConnection connection) {
        return connection == null ? null : identities.get(connection.id());
    }
}
