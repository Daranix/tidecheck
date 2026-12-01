package io.tidecheck.api;

import jakarta.ws.rs.core.Application;
import org.eclipse.microprofile.openapi.annotations.Components;
import org.eclipse.microprofile.openapi.annotations.OpenAPIDefinition;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeIn;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeType;
import org.eclipse.microprofile.openapi.annotations.info.Info;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityScheme;
import org.eclipse.microprofile.openapi.annotations.security.SecuritySchemes;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Central OpenAPI 3 specification metadata, security schemes, and tags for Swagger UI. */
@OpenAPIDefinition(
        info = @Info(
                title = "Tidecheck Container Security & MCP API",
                version = "0.1.0",
                description = "REST API and Streamable HTTP Model Context Protocol (MCP) server for container "
                        + "image vulnerability scanning (Trivy, Grype, Syft, Dockle), finding triage, registry "
                        + "integrations, UTC cron schedules, operator accounts, and admin-only API keys."),
        security = {
            @SecurityRequirement(name = "cookieAuth"),
            @SecurityRequirement(name = "bearerAuth"),
            @SecurityRequirement(name = "apiKeyAuth")
        },
        components = @Components(
                schemas = {
                    @org.eclipse.microprofile.openapi.annotations.media.Schema(
                            name = "ErrorResponse",
                            implementation = ErrorResponse.class)
                }),
        tags = {
            @Tag(name = "Authentication", description = "Session login, logout, profile, and OIDC status"),
            @Tag(name = "API Keys", description = "Admin-only API keys for external MCP and REST automation"),
            @Tag(name = "MCP Server", description = "Streamable HTTP JSON-RPC 2.0 Model Context Protocol endpoint"),
            @Tag(name = "Dashboard", description = "Aggregated container vulnerability and scan posture summary"),
            @Tag(name = "Images", description = "Tracked container image inventory and OCI archive imports"),
            @Tag(name = "Scans", description = "Vulnerability scan triggering, status polling, and live logs"),
            @Tag(name = "Findings", description = "Normalized CVE/finding search, status triage, and AI explanation"),
            @Tag(name = "Container Registries", description = "Container registry connections, validation, and discovery"),
            @Tag(name = "Schedules", description = "Recurring UTC cron scan schedules and execution runs"),
            @Tag(name = "Settings", description = "Default scanners and AI provider configuration"),
            @Tag(name = "AI Proxy", description = "Server-side OpenAI-compatible SSE proxy for AI Chat"),
            @Tag(name = "Users", description = "Admin-only operator account management"),
            @Tag(name = "Health", description = "Liveness and readiness probes")
        })
@SecuritySchemes({
    @SecurityScheme(
            securitySchemeName = "cookieAuth",
            type = SecuritySchemeType.APIKEY,
            in = SecuritySchemeIn.COOKIE,
            apiKeyName = "tidecheck_session",
            description = "HttpOnly signed session cookie issued by /api/auth/login or /api/auth/oidc/login."),
    @SecurityScheme(
            securitySchemeName = "bearerAuth",
            type = SecuritySchemeType.HTTP,
            scheme = "bearer",
            bearerFormat = "JWT or tc_... API Key",
            description = "Authorization: Bearer <token> accepting either a session JWT or an admin tc_... API key."),
    @SecurityScheme(
            securitySchemeName = "apiKeyAuth",
            type = SecuritySchemeType.APIKEY,
            in = SecuritySchemeIn.HEADER,
            apiKeyName = "X-API-Key",
            description = "Admin-only API key header (tc_<prefix>_<secret>).")
})
public class OpenApiConfig extends Application {
}
