package io.tidecheck.feature.auth.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Capabilities an API key (PAT) can carry. The owner picks them at creation and the effective
 * authority is the intersection with the owner's role: an admin-only scope is rejected for a
 * non-admin owner.
 */
public enum ApiScope {

    REST_READ("rest:read", false),
    REST_WRITE("rest:write", false),
    REST_ADMIN("rest:admin", true),
    MCP_READ("mcp:read", false),
    MCP_SCAN("mcp:scan", false),
    MCP_TRIAGE("mcp:triage", false),
    MCP_SCHEDULE("mcp:schedule", false);

    private final String value;
    private final boolean adminOnly;

    ApiScope(String value, boolean adminOnly) {
        this.value = value;
        this.adminOnly = adminOnly;
    }

    public String value() {
        return value;
    }

    public boolean adminOnly() {
        return adminOnly;
    }

    public static Optional<ApiScope> from(String value) {
        return Arrays.stream(values()).filter(scope -> scope.value.equals(value)).findFirst();
    }

    public static List<String> catalog() {
        return Arrays.stream(values()).map(ApiScope::value).toList();
    }

    /** Scope required for a REST call. Admin surfaces need {@code rest:admin}. */
    public static String requiredForRest(String method, String path) {
        String normalized = path.startsWith("/") ? path.substring(1) : path;
        if (normalized.startsWith("api/settings")
                || normalized.startsWith("api/users")
                || normalized.startsWith("api/api-keys")) {
            return REST_ADMIN.value;
        }
        return switch (method == null ? "GET" : method.toUpperCase(Locale.ROOT)) {
            case "GET", "HEAD", "OPTIONS", "TRACE" -> REST_READ.value;
            default -> REST_WRITE.value;
        };
    }

    /** Scope required for an MCP tool call. */
    public static String requiredForMcpTool(String tool) {
        return switch (tool == null ? "" : tool) {
            case "triage_finding" -> MCP_TRIAGE.value;
            case "create_scan_schedule", "toggle_scan_schedule", "delete_scan_schedule" -> MCP_SCHEDULE.value;
            case "register_image", "trigger_image_scan", "wait_for_scan" -> MCP_SCAN.value;
            default -> MCP_READ.value;
        };
    }
}
