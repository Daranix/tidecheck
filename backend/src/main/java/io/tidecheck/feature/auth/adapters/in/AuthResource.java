package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.IssuedSession;
import io.tidecheck.feature.auth.domain.SessionRejected;
import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.auth.domain.AuthSource;
import io.tidecheck.feature.auth.application.UserService;
import io.tidecheck.feature.auth.application.SessionService;
import io.tidecheck.feature.auth.application.AuthService;
import io.tidecheck.domain.User;
import io.tidecheck.domain.UserSession;
import io.tidecheck.feature.auth.application.OidcSettings;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/auth")
@Tag(name = "Authentication")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class AuthResource {

    private final AuthService authService;
    private final UserService users;
    private final OidcSettings oidcSettings;
    private final SessionService sessions;

    @ConfigProperty(name = "tidecheck.auth.session-ttl", defaultValue = "PT12H")
    Duration shortSessionTtl;

    public record LoginRequest(
            @NotBlank(message = "Username is required") String username,
            @NotNull(message = "Password is required") char[] password,
            boolean rememberMe) {
    }

    public record ChangePasswordRequest(
            @NotNull(message = "Current password is required") char[] currentPassword,
            @NotNull(message = "New password is required") char[] newPassword) {
    }

    public record UpdateProfileRequest(
            @Size(max = 128, message = "Name must be at most 128 characters") String displayName,
            @Email(message = "Email is not valid") @Size(max = 320, message = "Email must be at most 320 characters") String email) {
    }

    public record AuthConfigView(boolean ssoEnabled, String providerName) {
    }

    public record SessionView(
            String username,
            String displayName,
            User.Role role,
            String authSource,
            boolean hasPassword,
            String email) {
    }

    public record LoginView(String username, User.Role role) {
    }

    public record SessionEntry(
            String jtid, Instant createdAt, Instant lastSeenAt, Instant expiresAt, boolean current) {
    }

    /** Public: the sign-in screen asks whether single sign-on is available. */
    @GET
    @Path("/config")
    @Operation(summary = "Get authentication configuration", description = "Public endpoint returning whether OIDC single sign-on is enabled and the provider name.")
    @APIResponse(responseCode = "200", description = "Authentication configuration", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AuthConfigView.class)))
    public AuthConfigView config() {
        return new AuthConfigView(oidcSettings.enabled(), oidcSettings.providerName());
    }

    @GET
    @Path("/me")
    @Operation(summary = "Get current operator session", description = "Returns the authenticated operator profile, role, and authentication source.")
    @APIResponse(responseCode = "200", description = "Authenticated operator session", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SessionView.class)))
    @APIResponse(responseCode = "401", description = "No authenticated session")
    public Response me(@Context SecurityContext securityContext) {
        String username = principalName(securityContext);
        return users.findByUsername(username)
                .map(user -> Response.ok(sessionPayload(user, securityContext.getAuthenticationScheme())).build())
                .orElseGet(AuthResponses::unauthorized);
    }

    /** Self-service update for the signed-in operator's display name and contact email. */
    @PATCH
    @Path("/profile")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Updated operator session", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SessionView.class)))
    @APIResponse(responseCode = "400", description = "Invalid profile values")
    @APIResponse(responseCode = "401", description = "No authenticated session")
    public Response updateProfile(
            @Valid UpdateProfileRequest request,
            @Context SecurityContext securityContext) {
        String username = principalName(securityContext);
        try {
            User updated = users.updateOwnProfile(
                    username,
                    request == null ? null : request.displayName(),
                    request == null ? null : request.email());
            return Response.ok(sessionPayload(updated, securityContext.getAuthenticationScheme())).build();
        } catch (Rejected rejection) {
            return AuthResponses.reject(rejection);
        }
    }

    @PUT
    @Path("/profile")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Updated operator session", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SessionView.class)))
    @APIResponse(responseCode = "400", description = "Invalid profile values")
    @APIResponse(responseCode = "401", description = "No authenticated session")
    public Response replaceProfile(
            @Valid UpdateProfileRequest request,
            @Context SecurityContext securityContext) {
        return updateProfile(request, securityContext);
    }

    private static SessionView sessionPayload(User user, String authSource) {
        return new SessionView(
                user.username,
                user.displayName,
                user.role,
                authSource,
                user.hasPassword(),
                user.email);
    }

    @POST
    @Path("/login")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Sign in with local credentials", description = "Issues an HttpOnly access JWT and a rotating refresh token. rememberMe extends the session to 30 days.")
    @APIResponse(responseCode = "200", description = "Local login succeeded", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = LoginView.class)))
    @APIResponse(responseCode = "400", description = "Invalid login payload")
    @APIResponse(responseCode = "401", description = "Invalid credentials")
    public Response login(@Valid LoginRequest request) {
        User user = null;
        try {
            if (request != null) {
                user = users.authenticate(request.username(), request.password()).orElse(null);
            }
        } finally {
            if (request != null && request.password() != null) {
                Arrays.fill(request.password(), '\0');
            }
        }
        if (user == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(Map.of("error", "invalid credentials"))
                    .build();
        }
        users.recordLogin(user.username);
        Duration ttl = request.rememberMe() ? SessionService.ABSOLUTE_TTL : shortSessionTtl;
        IssuedSession issued = sessions.create(user.id, ttl);
        return Response.ok(new LoginView(user.username, user.role))
                .cookie(accessCookie(user, issued))
                .cookie(refreshCookie(issued))
                .build();
    }

    @POST
    @Path("/refresh")
    @Operation(summary = "Rotate the refresh token", description = "Public endpoint that reads the refresh cookie, rotates it and issues a new access JWT.")
    @APIResponse(responseCode = "204", description = "Tokens rotated")
    @APIResponse(responseCode = "401", description = "Missing, expired, revoked or replayed refresh token")
    public Response refresh(@Context HttpHeaders headers) {
        String rawRefresh = refreshToken(headers);
        try {
            IssuedSession issued = sessions.rotate(rawRefresh);
            Optional<User> user = users.findById(issued.session().userId);
            if (user.isEmpty() || user.get().status != User.Status.ACTIVE) {
                return unauthorizedRefresh();
            }
            return Response.noContent()
                    .cookie(accessCookie(user.get(), issued))
                    .cookie(refreshCookie(issued))
                    .build();
        } catch (SessionRejected rejected) {
            return unauthorizedRefresh();
        }
    }

    @POST
    @Path("/logout")
    @APIResponse(responseCode = "204", description = "Session cleared")
    public Response logout(@Context HttpHeaders headers) {
        sessions.revoke(refreshToken(headers));
        return Response.noContent()
                .cookie(authService.clearedAccessCookie())
                .cookie(authService.clearedRefreshCookie())
                .build();
    }

    @GET
    @Path("/sessions")
    @APIResponse(responseCode = "200", description = "Active sessions of the caller", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SessionEntry[].class)))
    public Response listSessions(@Context HttpHeaders headers, @Context SecurityContext securityContext) {
        Optional<User> user = users.findByUsername(principalName(securityContext));
        if (user.isEmpty()) {
            return AuthResponses.unauthorized();
        }
        String currentJtid = sessions.current(refreshToken(headers)).map(session -> session.jtid).orElse(null);
        List<SessionEntry> entries = sessions.listActive(user.get().id).stream()
                .map(session -> new SessionEntry(
                        session.jtid,
                        session.createdAt,
                        session.lastSeenAt,
                        session.expiresAt,
                        session.jtid.equals(currentJtid)))
                .toList();
        return Response.ok(entries).build();
    }

    @DELETE
    @Path("/sessions/{jtid}")
    @APIResponse(responseCode = "204", description = "Session revoked")
    @APIResponse(responseCode = "404", description = "Session not found for the caller")
    public Response revokeSession(@PathParam("jtid") String jtid, @Context SecurityContext securityContext) {
        Optional<User> user = users.findByUsername(principalName(securityContext));
        if (user.isEmpty()) {
            return AuthResponses.unauthorized();
        }
        return sessions.revoke(user.get().id, jtid)
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND).build();
    }

    @DELETE
    @Path("/sessions")
    @APIResponse(responseCode = "204", description = "Every other session revoked")
    public Response revokeOtherSessions(@Context HttpHeaders headers, @Context SecurityContext securityContext) {
        Optional<User> user = users.findByUsername(principalName(securityContext));
        if (user.isEmpty()) {
            return AuthResponses.unauthorized();
        }
        String currentJtid = sessions.current(refreshToken(headers)).map(session -> session.jtid).orElse(null);
        if (currentJtid != null) {
            sessions.revokeOthers(user.get().id, currentJtid);
        }
        return Response.noContent().build();
    }

    /**
     * Self-service password change. The rotation bumps the session epoch, which revokes every
     * token minted before it, so the caller gets a brand new session and cookies.
     */
    @POST
    @Path("/password")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Password changed and session reissued", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = LoginView.class)))
    @APIResponse(responseCode = "400", description = "Invalid password change")
    @APIResponse(responseCode = "401", description = "Current password invalid")
    public Response changePassword(
            @Valid ChangePasswordRequest request,
            @Context SecurityContext securityContext) {
        String username = principalName(securityContext);
        try {
            User user = users.changeOwnPassword(username, request.currentPassword(), request.newPassword());
            sessions.revokeAll(user.id);
            IssuedSession issued = sessions.create(user.id, shortSessionTtl);
            return Response.ok(new LoginView(user.username, user.role))
                    .cookie(accessCookie(user, issued))
                    .cookie(refreshCookie(issued))
                    .build();
        } catch (Rejected rejection) {
            return AuthResponses.reject(rejection);
        } finally {
            Arrays.fill(request.currentPassword(), '\0');
            Arrays.fill(request.newPassword(), '\0');
        }
    }

    private Response unauthorizedRefresh() {
        return Response.status(Response.Status.UNAUTHORIZED)
                .entity(Map.of("error", "invalid refresh token"))
                .cookie(authService.clearedAccessCookie())
                .cookie(authService.clearedRefreshCookie())
                .build();
    }

    private jakarta.ws.rs.core.NewCookie accessCookie(User user, IssuedSession issued) {
        return authService.accessCookie(authService.issueAccess(
                user.username, AuthSource.LOCAL, user.sessionEpoch, issued.session().jtid));
    }

    private jakarta.ws.rs.core.NewCookie refreshCookie(IssuedSession issued) {
        long remaining = Duration.between(Instant.now(), issued.session().expiresAt).getSeconds();
        return authService.refreshCookie(issued.refreshToken(), Math.max(1, Math.toIntExact(remaining)));
    }

    private String refreshToken(HttpHeaders headers) {
        if (headers == null || headers.getCookies() == null) {
            return null;
        }
        jakarta.ws.rs.core.Cookie cookie = headers.getCookies().get(authService.refreshCookieName());
        return cookie == null ? null : cookie.getValue();
    }

    private static String principalName(SecurityContext securityContext) {
        if (securityContext == null || securityContext.getUserPrincipal() == null) {
            return "";
        }
        return securityContext.getUserPrincipal().getName();
    }
}
