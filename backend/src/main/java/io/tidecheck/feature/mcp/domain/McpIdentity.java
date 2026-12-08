package io.tidecheck.feature.mcp.domain;

import java.util.Set;

public record McpIdentity(String actor, Set<String> scopes, boolean apiKey) {
}
