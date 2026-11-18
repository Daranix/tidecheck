package io.tidecheck.security;

import jakarta.inject.Inject;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

@Path("/api/auth")
public class AuthResource {

    private final AuthService authService;

    @Inject
    public AuthResource(AuthService authService) {
        this.authService = authService;
    }

    public record LoginRequest(String username, char[] password) {
    }

    @GET
    @Path("/me")
    public Response me(@jakarta.ws.rs.core.Context jakarta.ws.rs.core.SecurityContext securityContext) {
        return Response.ok(Map.of("username", securityContext.getUserPrincipal().getName())).build();
    }

    @POST
    @Path("/login")
    public Response login(LoginRequest request) {
        if (request == null
                || !authService.verifyCredentials(request.username(), request.password())) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(Map.of("error", "invalid credentials"))
                    .build();
        }
        String token = authService.issueSession(request.username());
        int maxAge = Math.toIntExact(authService.sessionTtl().getSeconds());
        NewCookie cookie = new NewCookie.Builder(authService.cookieName())
                .value(token)
                .path("/")
                .httpOnly(true)
                .secure(authService.secureCookie())
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAge)
                .build();
        return Response.ok(Map.of("username", request.username())).cookie(cookie).build();
    }

    @POST
    @Path("/logout")
    public Response logout(@CookieParam("tidecheck_session") Cookie cookie) {
        NewCookie expired = new NewCookie.Builder(authService.cookieName())
                .value("")
                .path("/")
                .httpOnly(true)
                .secure(authService.secureCookie())
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(0)
                .build();
        return Response.noContent().cookie(expired).build();
    }
}
