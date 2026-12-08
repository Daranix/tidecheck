package io.tidecheck.feature.mcp.adapters.in;

import io.tidecheck.feature.mcp.domain.McpIdentity;
import io.tidecheck.feature.auth.domain.AccessToken;
import io.tidecheck.feature.auth.adapters.in.SessionFilter;
import io.tidecheck.feature.mcp.application.McpIdentityRegistry;
import io.tidecheck.feature.auth.domain.AuthenticatedKey;
import io.tidecheck.feature.auth.application.ApiKeyService;
import io.tidecheck.feature.auth.application.UserService;
import io.tidecheck.feature.auth.application.AuthService;
import io.tidecheck.domain.User;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Authenticates the MCP HTTP endpoint, which is a Vert.x route and therefore never passes
 * through the JAX-RS {@link SessionFilter}.
 *
 * <p>Accepts an API key ({@code X-API-Key} or {@code Bearer tc_...}) or the access JWT from its
 * HttpOnly cookie (the SPA). API keys carry scopes; the tool layer enforces them per tool.
 * Cookie-authenticated unsafe requests are checked against the allowed origins (CSRF).
 */
@ApplicationScoped
public class McpAuthFilter {

    private static final int ORDER = -10_000;
    private final AuthService authService;
    private final UserService users;
    private final ApiKeyService apiKeyService;
    private final McpIdentityRegistry registry;
    private final List<String> allowedOrigins;

    @Inject
    public McpAuthFilter(
            AuthService authService,
            UserService users,
            ApiKeyService apiKeyService,
            McpIdentityRegistry registry,
            @ConfigProperty(name = "tidecheck.auth.allowed-origins") Optional<String> allowedOrigins) {
        this(authService, users, apiKeyService, registry, allowedOrigins.orElse(""));
    }

    McpAuthFilter(
            AuthService authService,
            UserService users,
            ApiKeyService apiKeyService,
            McpIdentityRegistry registry,
            String allowedOrigins) {
        this.authService = authService;
        this.users = users;
        this.apiKeyService = apiKeyService;
        this.registry = registry;
        this.allowedOrigins = parseOrigins(allowedOrigins);
    }

    void register(@Observes Router router) {
        router.route("/api/mcp*").order(ORDER).blockingHandler(this::handle);
    }

    private void handle(RoutingContext rc) {
        HttpServerRequest request = rc.request();
        String apiKeyHeader = request.getHeader("X-API-Key");
        String authHeader = request.getHeader("Authorization");
        String bearer = (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7))
                ? authHeader.substring(7).trim()
                : null;
        String rawApiKey = (apiKeyHeader != null && !apiKeyHeader.isBlank())
                ? apiKeyHeader.trim()
                : (ApiKeyService.isApiKeyFormat(bearer) ? bearer : null);

        if (rawApiKey != null) {
            Optional<AuthenticatedKey> key = QuarkusTransaction.requiringNew()
                    .call(() -> apiKeyService.authenticate(rawApiKey));
            if (key.isEmpty()) {
                unauthorized(rc);
                return;
            }
            storeIdentity(rc, key.get().user().username, key.get().scopes(), true);
            rc.next();
            return;
        }

        if (!isSafe(request.method().name()) && !originAllowed(rc)) {
            forbidden(rc, "invalid origin");
            return;
        }

        String token = bearer;
        if (token == null || token.isEmpty()) {
            Cookie cookie = request.getCookie(authService.accessCookieName());
            token = cookie == null ? null : cookie.getValue();
        }
        Optional<AccessToken> access = authService.verifyAccess(token);
        if (access.isEmpty()) {
            unauthorized(rc);
            return;
        }
        Optional<User> user = QuarkusTransaction.requiringNew()
                .call(() -> users.forSession(access.get().username(), access.get().sessionEpoch()));
        if (user.isEmpty()) {
            unauthorized(rc);
            return;
        }
        storeIdentity(rc, user.get().username, Set.of(), false);
        rc.next();
    }

    private void storeIdentity(RoutingContext rc, String actor, Set<String> scopes, boolean apiKey) {
        String sessionId = rc.request().getHeader("Mcp-Session-Id");
        if ("DELETE".equals(rc.request().method().name())) {
            registry.remove(sessionId);
            return;
        }
        registry.put(sessionId, new McpIdentity(actor, scopes, apiKey));
    }

    private boolean originAllowed(RoutingContext rc) {
        String origin = rc.request().getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return true;
        }
        String normalized = normalizeOrigin(origin);
        if (allowedOrigins.contains(normalized)) {
            return true;
        }
        String authority = rc.request().host();
        return normalized.equals(normalizeOrigin(rc.request().scheme() + "://" + authority));
    }

    private static List<String> parseOrigins(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(McpAuthFilter::normalizeOrigin)
                .toList();
    }

    private static String normalizeOrigin(String origin) {
        String value = origin.trim().toLowerCase(Locale.ROOT);
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static boolean isSafe(String method) {
        return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);
    }

    private static void unauthorized(RoutingContext rc) {
        rc.response()
                .setStatusCode(401)
                .putHeader("Content-Type", "application/json")
                .end("{\"error\":\"unauthorized\"}");
    }

    private static void forbidden(RoutingContext rc, String message) {
        rc.response()
                .setStatusCode(403)
                .putHeader("Content-Type", "application/json")
                .end("{\"error\":\"" + message + "\"}");
    }
}
