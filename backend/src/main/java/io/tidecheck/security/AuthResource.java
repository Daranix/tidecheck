package io.tidecheck.security;

import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.util.Arrays;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@Path("/api/auth")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class AuthResource {

    private final AuthService authService;
    private final UserService users;

    public record LoginRequest(
            @NotBlank(message = "Username is required") String username,
            @NotNull(message = "Password is required") char[] password) {
    }

    @GET
    @Path("/me")
    public Response me(@Context SecurityContext securityContext) {
        return Response.ok(Map.of("username", securityContext.getUserPrincipal().getName())).build();
    }

    @POST
    @Path("/login")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response login(@Valid LoginRequest request) {
        String username = null;
        try {
            if (request != null) {
                username = users.authenticate(request.username(), request.password())
                        .map(user -> user.username)
                        .orElse(null);
            }
        } finally {
            if (request != null && request.password() != null) {
                Arrays.fill(request.password(), '\0');
            }
        }
        if (username == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(Map.of("error", "invalid credentials"))
                    .build();
        }
        String token = authService.issueSession(username);
        int maxAge = Math.toIntExact(authService.sessionTtl().getSeconds());
        NewCookie cookie = new NewCookie.Builder(authService.cookieName())
                .value(token)
                .path("/")
                .httpOnly(true)
                .secure(authService.secureCookie())
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAge)
                .build();
        return Response.ok(Map.of("username", username)).cookie(cookie).build();
    }

    @POST
    @Path("/logout")
    public Response logout() {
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
