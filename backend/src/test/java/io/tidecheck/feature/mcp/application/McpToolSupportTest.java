package io.tidecheck.feature.mcp.application;

import io.tidecheck.feature.mcp.domain.McpIdentity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.ToolCallException;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.mcp.application.McpIdentityRegistry;
import java.util.Set;
import org.junit.jupiter.api.Test;

class McpToolSupportTest {

    private final McpIdentityRegistry identities = mock(McpIdentityRegistry.class);
    private final McpConnection connection = mock(McpConnection.class);
    private final McpToolSupport support = new McpToolSupport(identities);

    @Test
    void apiKeyWithoutTheRequiredScopeIsRejected() {
        when(connection.id()).thenReturn("session-1");
        when(identities.get("session-1")).thenReturn(
                new McpIdentity("admin", Set.of(), true));

        assertThrows(ToolCallException.class, () -> support.require(connection, ApiScope.MCP_READ));
    }

    @Test
    void apiKeyWithTheRequiredScopeIsAccepted() {
        when(connection.id()).thenReturn("session-1");
        when(identities.get("session-1")).thenReturn(
                new McpIdentity("admin", Set.of(ApiScope.MCP_READ.value()), true));

        support.require(connection, ApiScope.MCP_READ);
    }

    @Test
    void sessionCallersAreBoundedByTheirRoleNotByKeyScopes() {
        when(connection.id()).thenReturn("session-1");
        when(identities.get("session-1")).thenReturn(
                new McpIdentity("ada", Set.of(), false));

        support.require(connection, ApiScope.MCP_READ);
        assertEquals("ada", support.actor(connection));
    }

    @Test
    void unknownSessionFallsBackToTheMcpActor() {
        when(connection.id()).thenReturn("missing");

        assertEquals("mcp", support.actor(connection));
    }
}
