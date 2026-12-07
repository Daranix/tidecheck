package io.tidecheck.feature.auth.adapters.in;

import java.util.UUID;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.application.UserService;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.domain.User;
import io.tidecheck.api.PageView;
import io.tidecheck.feature.auth.application.UserService.RegisterUser;
import io.tidecheck.feature.auth.application.UserService.UpdateUser;
import io.tidecheck.feature.auth.application.UserService.UserView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * Administrator-only account management. Every method is gated by {@link AdminOnlyFilter},
 * which answers {@code 403} before the method is reached.
 */
@Path("/api/users")
@Tag(name = "Users")
@RequiresRole(User.Role.ADMIN)
@RequiresScope(ApiScope.REST_ADMIN)
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class UserResource {

    private final UserService users;

    public record ResetPasswordRequest(@NotNull(message = "Password is required") char[] password) {
    }

    @GET
    @Operation(summary = "List operator accounts (Admin only)")
    public PageView<UserView> list(
            @QueryParam("q") String query,
            @BeanParam @Valid PageQueryParams pageQuery) {
        return users.list(query, pageQuery.page(), pageQuery.size());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "201", description = "User created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = UserView.class)))
    @APIResponse(responseCode = "400", description = "Validation or policy rejection")
    @APIResponse(responseCode = "409", description = "User already exists")
    public Response create(@Valid RegisterUser request) {
        try {
            return Response.status(Response.Status.CREATED).entity(users.create(request)).build();
        } catch (UserService.Rejected rejection) {
            return AuthResponses.reject(rejection);
        } finally {
            if (request != null && request.password() != null) {
                Arrays.fill(request.password(), '\0');
            }
        }
    }

    @PATCH
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "User updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = UserView.class)))
    @APIResponse(responseCode = "400", description = "Invalid user update")
    @APIResponse(responseCode = "404", description = "User not found")
    @APIResponse(responseCode = "409", description = "Username or email conflict")
    public Response update(
            @PathParam("id") UUID id,
            @Valid UpdateUser request,
            @Context SecurityContext securityContext) {
        try {
            return Response.ok(users.update(id, request, actor(securityContext))).build();
        } catch (UserService.Rejected rejection) {
            return AuthResponses.reject(rejection);
        }
    }

    @DELETE
    @Path("/{id}")
    @APIResponse(responseCode = "204", description = "User deleted")
    @APIResponse(responseCode = "404", description = "User not found")
    @APIResponse(responseCode = "409", description = "User cannot be deleted")
    public Response delete(@PathParam("id") UUID id, @Context SecurityContext securityContext) {
        try {
            users.delete(id, actor(securityContext));
            return Response.noContent().build();
        } catch (UserService.Rejected rejection) {
            return AuthResponses.reject(rejection);
        }
    }

    @POST
    @Path("/{id}/password")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "204", description = "Password reset")
    @APIResponse(responseCode = "400", description = "Invalid password")
    @APIResponse(responseCode = "404", description = "User not found")
    public Response resetPassword(
            @PathParam("id") UUID id,
            @Valid ResetPasswordRequest request,
            @Context SecurityContext securityContext) {
        try {
            users.resetPassword(id, request.password(), actor(securityContext));
            return Response.noContent().build();
        } catch (UserService.Rejected rejection) {
            return AuthResponses.reject(rejection);
        } finally {
            if (request != null && request.password() != null) {
                Arrays.fill(request.password(), '\0');
            }
        }
    }

    private static String actor(SecurityContext securityContext) {
        return securityContext == null || securityContext.getUserPrincipal() == null
                ? ""
                : securityContext.getUserPrincipal().getName();
    }
}
