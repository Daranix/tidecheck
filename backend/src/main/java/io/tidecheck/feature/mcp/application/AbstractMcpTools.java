package io.tidecheck.feature.mcp.application;

import io.tidecheck.feature.mcp.domain.ProgressEvent;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.ToolResponse;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Small template shared by the MCP tool classes: scope check, error mapping and progress. */
public abstract class AbstractMcpTools {

    @Inject
    protected McpToolSupport support;

    protected ToolResponse execute(
            McpConnection connection, ApiScope scope, Supplier<Map<String, Object>> work) {
        support.require(connection, scope);
        try {
            return ToolResponse.structuredSuccess(work.get());
        } catch (Exception exception) {
            return ToolResponse.structuredError(Map.of("error", McpToolSupport.errorMessage(exception)));
        }
    }

    protected ToolResponse execute(
            McpConnection connection,
            ApiScope scope,
            Progress progress,
            Function<Consumer<ProgressEvent>, Map<String, Object>> work) {
        support.require(connection, scope);
        try {
            return ToolResponse.structuredSuccess(work.apply(support.progress(progress)));
        } catch (Exception exception) {
            return ToolResponse.structuredError(Map.of("error", McpToolSupport.errorMessage(exception)));
        }
    }
}
