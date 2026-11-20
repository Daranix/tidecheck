package io.tidecheck.security;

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
import java.security.Principal;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Denies anonymous requests to /api. Only POST /api/auth/login is exempt.
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class SessionFilter implements ContainerRequestFilter {

    private final AuthService authService;

    @Override
    public void filter(ContainerRequestContext context) {
        String path = context.getUriInfo().getPath();
        String normalized = path.startsWith("/") ? path.substring(1) : path;
        if (!normalized.startsWith("api/") || isLoginRequest(normalized, context.getMethod())) {
            return;
        }

        String authHeader = context.getHeaderString("Authorization");
        String token = (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7))
                ? authHeader.substring(7).trim()
                : null;
        if (token == null || token.isEmpty()) {
            Cookie cookie = context.getCookies().get(authService.cookieName());
            token = cookie == null ? null : cookie.getValue();
        }
        Optional<AuthService.Session> session = authService.verifySession(token);

        if (session.isEmpty()) {
            context.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "unauthorized"))
                    .build());
            return;
        }

        context.setSecurityContext(new SessionSecurityContext(
                session.get().username(), context.getSecurityContext().isSecure()));
    }

    private static boolean isLoginRequest(String path, String method) {
        return "api/auth/login".equals(path) && "POST".equalsIgnoreCase(method);
    }

    private record SessionSecurityContext(String username, boolean secure) implements SecurityContext {

        @Override
        public Principal getUserPrincipal() {
            return () -> username;
        }

        @Override
        public boolean isUserInRole(String role) {
            return false;
        }

        @Override
        public boolean isSecure() {
            return secure;
        }

        @Override
        public String getAuthenticationScheme() {
            return "BEARER";
        }
    }
}
