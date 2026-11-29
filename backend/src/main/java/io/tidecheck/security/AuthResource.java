package io.tidecheck.security;

import io.tidecheck.domain.User;
import io.tidecheck.security.oidc.OidcSettings;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.util.Arrays;
import java.util.Map;
import lombok.RequiredArgsConstructor;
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

    public record LoginRequest(
            @NotBlank(message = "Username is required") String username,
            @NotNull(message = "Password is required") char[] password) {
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
        } catch (UserService.Rejected rejection) {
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
    @Operation(summary = "Sign in with local credentials", description = "Issues an HttpOnly tidecheck_session cookie for valid local credentials.")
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
        String token = authService.issueSession(user.username, AuthService.Source.LOCAL, user.sessionEpoch);
        return Response.ok(new LoginView(user.username, user.role))
                .cookie(authService.sessionCookie(token))
                .build();
    }

    /**
     * Self-service password change. The response re-issues the caller's cookie because the
     * rotation bumps the session epoch, which revokes every token minted before it.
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
            String token = authService.issueSession(user.username, AuthService.Source.LOCAL, user.sessionEpoch);
            return Response.ok(new LoginView(user.username, user.role))
                    .cookie(authService.sessionCookie(token))
                    .build();
        } catch (UserService.Rejected rejection) {
            return AuthResponses.reject(rejection);
        } finally {
            Arrays.fill(request.currentPassword(), '\0');
            Arrays.fill(request.newPassword(), '\0');
        }
    }

    @POST
    @Path("/logout")
    @APIResponse(responseCode = "204", description = "Session cleared")
    public Response logout() {
        return Response.noContent().cookie(authService.clearedSessionCookie()).build();
    }

    private static String principalName(SecurityContext securityContext) {
        if (securityContext == null || securityContext.getUserPrincipal() == null) {
            return "";
        }
        return securityContext.getUserPrincipal().getName();
    }
}
