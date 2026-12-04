package io.tidecheck.feature.mcp.application;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Identity resolved by {@link McpAuthFilter} for each MCP session.
 *
 * <p>The MCP transport is a Vert.x route with no JAX-RS request context, so the tool layer cannot
 * read a request-scoped bean. The filter stores the authenticated actor and the API key scopes
 * under the {@code Mcp-Session-Id} that the extension exposes to tools as {@code McpConnection.id()}.
 */
@ApplicationScoped
public class McpIdentityRegistry {

    public record Identity(String actor, Set<String> scopes, boolean apiKey) {
    }

    private final Map<String, Identity> identities = new ConcurrentHashMap<>();

    public void put(String sessionId, Identity identity) {
        if (sessionId != null && !sessionId.isBlank()) {
            identities.put(sessionId, identity);
        }
    }

    public Identity get(String sessionId) {
        return sessionId == null ? null : identities.get(sessionId);
    }

    public void remove(String sessionId) {
        if (sessionId != null) {
            identities.remove(sessionId);
        }
    }
}
