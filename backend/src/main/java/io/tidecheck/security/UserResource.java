package io.tidecheck.security;

import io.tidecheck.api.PageView;
import io.tidecheck.security.UserService.RegisterUser;
import io.tidecheck.security.UserService.UpdateUser;
import io.tidecheck.security.UserService.UserView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * Administrator-only account management. Every method is gated by {@link AdminOnlyFilter},
 * which answers {@code 403} before the method is reached.
 */
@Path("/api/users")
@Tag(name = "Users")
@AdminOnly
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
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        return users.list(query, page, size);
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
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
    public Response update(
            @PathParam("id") Long id,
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
    public Response delete(@PathParam("id") Long id, @Context SecurityContext securityContext) {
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
    public Response resetPassword(
            @PathParam("id") Long id,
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
