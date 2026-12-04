package io.tidecheck.feature.registry.adapters.in;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.registry.application.ContainerRegistryService;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;

/** Container registry inventory tool. */
@ApplicationScoped
public class RegistryTools extends AbstractMcpTools {

    @Inject
    ContainerRegistryService registryService;

    @Tool(name = "list_registries", description = "List configured container registry connections (never exposes stored secrets).")
    ToolResponse listRegistries(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () ->
                Map.of("registries", QuarkusTransaction.requiringNew().call(registryService::list)));
    }
}
