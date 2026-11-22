package io.tidecheck.security;

import io.tidecheck.domain.User;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;
import java.security.Principal;
import java.util.Optional;
import java.util.Set;

/**
 * Denies anonymous requests to /api, resolves either an admin API key ({@code tc_...} via
 * {@code Authorization: Bearer} or {@code X-API-Key}) or the session against the stored account
 * (status and revocation epoch) and exposes the account's role to the JAX-RS security context.
 *
 * <p>Public endpoints: {@code POST /api/auth/login}, {@code GET /api/auth/config} and everything
 * under {@code /api/auth/oidc/}, which is authenticated by the OpenID Connect mechanism instead.
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class SessionFilter implements ContainerRequestFilter {

    private final AuthService authService;
    private final UserService users;
    private final ApiKeyService apiKeyService;

    @Inject
    public SessionFilter(AuthService authService, UserService users, ApiKeyService apiKeyService) {
        this.authService = authService;
        this.users = users;
        this.apiKeyService = apiKeyService;
    }

    SessionFilter(AuthService authService, UserService users) {
        this(authService, users, null);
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
            Optional<User> apiUser = apiKeyService == null
                    ? Optional.empty()
                    : apiKeyService.authenticate(rawApiKey);
            if (apiUser.isEmpty()) {
                context.abortWith(AuthResponses.unauthorized());
                return;
            }
            populateContext(context, apiUser.get(), AuthService.Source.API_KEY.name(), secure);
            return;
        }

        Optional<AuthService.Session> session = (bearerToken != null && !bearerToken.isEmpty())
                ? authService.verifySession(bearerToken)
                : Optional.empty();
        if (session.isEmpty()) {
            Cookie cookie = context.getCookies().get(authService.cookieName());
            String cookieToken = cookie == null ? null : cookie.getValue();
            session = authService.verifySession(cookieToken);
        }
        if (session.isEmpty()) {
            context.abortWith(AuthResponses.unauthorized());
            return;
        }
        Optional<User> user = users.forSession(session.get().username(), session.get().sessionEpoch());
        if (user.isEmpty()) {
            context.abortWith(AuthResponses.unauthorized());
            return;
        }

        populateContext(context, user.get(), session.get().source().name(), secure);
    }

    private static void populateContext(
            ContainerRequestContext context, User user, String scheme, boolean secure) {
        context.setProperty("tidecheck.role", user.role);
        context.setSecurityContext(new SessionSecurityContext(
                user.username,
                Set.of(user.role.name()),
                scheme,
                secure));
    }

    private static boolean isPublic(String path, String method) {
        if ("api/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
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
