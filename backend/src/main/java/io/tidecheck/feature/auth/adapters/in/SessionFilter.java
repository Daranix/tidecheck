package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.AccessToken;
import io.tidecheck.feature.auth.domain.AuthSource;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.application.UserService;
import io.tidecheck.feature.auth.application.ClientAccess;
import io.tidecheck.feature.auth.application.ApiKeyService;
import io.tidecheck.feature.auth.domain.AuthenticatedKey;
import io.tidecheck.feature.auth.application.AuthService;
import io.tidecheck.domain.User;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;
import java.net.URI;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Denies anonymous requests to /api, resolves either an API key ({@code tc_...} via
 * {@code Authorization: Bearer} or {@code X-API-Key}) or the access JWT from its HttpOnly cookie,
 * and exposes the account's role to the JAX-RS security context.
 *
 * <p>Because the access token travels in a cookie, unsafe methods authenticated that way must
 * come from an allowed origin (CSRF). {@code SameSite=Strict} is the first line of defence; this
 * filter rejects a mismatching {@code Origin} header.
 *
 * <p>Public endpoints: {@code POST /api/auth/login}, {@code POST /api/auth/refresh},
 * {@code GET /api/auth/config} and everything under {@code /api/auth/oidc/}.
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class SessionFilter implements ContainerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final AuthService authService;
    private final UserService users;
    private final ApiKeyService apiKeyService;
    private final ClientAccess clientAccess;
    private final List<String> allowedOrigins;

    @Inject
    public SessionFilter(
            AuthService authService,
            UserService users,
            ApiKeyService apiKeyService,
            ClientAccess clientAccess,
            @ConfigProperty(name = "tidecheck.auth.allowed-origins") Optional<String> allowedOrigins) {
        this(authService, users, apiKeyService, clientAccess, allowedOrigins.orElse(""));
    }

    SessionFilter(
            AuthService authService,
            UserService users,
            ApiKeyService apiKeyService,
            ClientAccess clientAccess,
            String allowedOrigins) {
        this.authService = authService;
        this.users = users;
        this.apiKeyService = apiKeyService;
        this.clientAccess = clientAccess;
        this.allowedOrigins = parseOrigins(allowedOrigins);
    }

    SessionFilter(AuthService authService, UserService users, ApiKeyService apiKeyService) {
        this(authService, users, apiKeyService, new ClientAccess(), "");
    }

    @Override
    public void filter(ContainerRequestContext context) {
        String path = context.getUriInfo().getPath();
        String normalized = path.startsWith("/") ? path.substring(1) : path;
        if (!normalized.startsWith("api/") || isPublic(normalized, context.getMethod())) {
            return;
        }

        boolean secure = context.getSecurityContext() != null && context.getSecurityContext().isSecure();
        String apiKeyHeader = context.getHeaderString("X-API-Key");
        String authHeader = context.getHeaderString("Authorization");
        String bearerToken = (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7))
                ? authHeader.substring(7).trim()
                : null;

        String rawApiKey = (apiKeyHeader != null && !apiKeyHeader.isBlank())
                ? apiKeyHeader.trim()
                : (ApiKeyService.isApiKeyFormat(bearerToken) ? bearerToken : null);
        if (rawApiKey != null) {
            Optional<AuthenticatedKey> apiKey = apiKeyService == null
                    ? Optional.empty()
                    : apiKeyService.authenticate(rawApiKey);
            if (apiKey.isEmpty()) {
                context.abortWith(AuthResponses.unauthorized());
                return;
            }
            AuthenticatedKey authenticated = apiKey.get();
            if (!normalized.startsWith("api/mcp")) {
                String required = ApiScope.requiredForRest(context.getMethod(), normalized);
                if (!authenticated.scopes().contains(required)) {
                    context.abortWith(Response.status(Response.Status.FORBIDDEN)
                            .type(MediaType.APPLICATION_JSON_TYPE)
                            .entity(Map.of("error", "missing scope: " + required))
                            .build());
                    return;
                }
            }
            clientAccess.set(authenticated.user().role, authenticated.scopes(), true);
            populateContext(
                    context,
                    authenticated.user(),
                    AuthSource.API_KEY.name(),
                    secure,
                    authenticated.scopes());
            return;
        }

        boolean cookieCredentials = bearerToken == null || bearerToken.isEmpty();
        if (cookieCredentials && !SAFE_METHODS.contains(context.getMethod().toUpperCase(Locale.ROOT))
                && !originAllowed(context)) {
            context.abortWith(Response.status(Response.Status.FORBIDDEN)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "invalid origin"))
                    .build());
            return;
        }

        Optional<AccessToken> access = (bearerToken != null && !bearerToken.isEmpty())
                ? authService.verifyAccess(bearerToken)
                : Optional.empty();
        if (access.isEmpty()) {
            Cookie cookie = context.getCookies().get(authService.accessCookieName());
            String cookieToken = cookie == null ? null : cookie.getValue();
            access = authService.verifyAccess(cookieToken);
        }
        if (access.isEmpty()) {
            context.abortWith(AuthResponses.unauthorized());
            return;
        }
        Optional<User> user = users.forSession(access.get().username(), access.get().sessionEpoch());
        if (user.isEmpty()) {
            context.abortWith(AuthResponses.unauthorized());
            return;
        }

        clientAccess.set(user.get().role, Set.of(), false);
        populateContext(context, user.get(), access.get().source().name(), secure, Set.of());
    }

    private boolean originAllowed(ContainerRequestContext context) {
        String origin = context.getHeaderString("Origin");
        if (origin == null || origin.isBlank()) {
            return true;
        }
        String normalized = normalizeOrigin(origin);
        if (allowedOrigins.contains(normalized)) {
            return true;
        }
        URI base = context.getUriInfo().getBaseUri();
        return normalized.equals(normalizeOrigin(base.getScheme() + "://" + base.getAuthority()));
    }

    private static List<String> parseOrigins(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(SessionFilter::normalizeOrigin)
                .toList();
    }

    private static String normalizeOrigin(String origin) {
        String value = origin.trim().toLowerCase(Locale.ROOT);
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static void populateContext(
            ContainerRequestContext context, User user, String scheme, boolean secure, Set<String> scopes) {
        context.setProperty("tidecheck.role", user.role);
        Set<String> roles = new java.util.HashSet<>();
        roles.add(user.role.name());
        roles.addAll(scopes);
        context.setSecurityContext(new SessionSecurityContext(
                user.username,
                Set.copyOf(roles),
                scheme,
                secure));
    }

    private static boolean isPublic(String path, String method) {
        if ("api/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
            return true;
        }
        if ("api/auth/refresh".equals(path) && "POST".equalsIgnoreCase(method)) {
            return true;
        }
        if ("api/auth/config".equals(path) && "GET".equalsIgnoreCase(method)) {
            return true;
        }
        return path.startsWith("api/auth/oidc/");
    }

    private record SessionSecurityContext(
            String username, Set<String> roles, String scheme, boolean secure) implements SecurityContext {

        @Override
        public Principal getUserPrincipal() {
            return () -> username;
        }

        @Override
        public boolean isUserInRole(String role) {
            return role != null && roles.contains(role);
        }

        @Override
        public boolean isSecure() {
            return secure;
        }

        @Override
        public String getAuthenticationScheme() {
            return scheme;
        }
    }
}
