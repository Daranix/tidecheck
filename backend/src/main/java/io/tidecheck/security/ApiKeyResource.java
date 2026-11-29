package io.tidecheck.security;

import io.tidecheck.security.ApiKeyService.ApiKeyView;
import io.tidecheck.security.ApiKeyService.CreateApiKeyRequest;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Admin-only API key management for external MCP and REST automation. */
@Path("/api/api-keys")
@Tag(name = "API Keys")
@AdminOnly
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ApiKeyResource {

    private final ApiKeyService apiKeyService;

    @GET
    @Operation(summary = "List API keys", description = "Admin-only. Lists all API key metadata without exposing secret tokens.")
    @APIResponse(responseCode = "200", description = "List of API key records", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ApiKeyView[].class)))
    @APIResponse(responseCode = "403", description = "Admin role required")
    public List<ApiKeyView> list() {
        return apiKeyService.listAll();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create API key", description = "Admin-only. Creates a new API key and returns the plaintext tc_... secret once.")
    @APIResponse(responseCode = "201", description = "API key created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = io.tidecheck.security.ApiKeyService.CreatedApiKeyView.class)))
    @APIResponse(responseCode = "400", description = "Validation failed")
    @APIResponse(responseCode = "403", description = "Admin role required")
    public Response create(
            @Valid CreateApiKeyRequest request,
            @Context SecurityContext securityContext) {
        String username = securityContext == null || securityContext.getUserPrincipal() == null
                ? ""
                : securityContext.getUserPrincipal().getName();
        return Response.status(Response.Status.CREATED)
                .entity(apiKeyService.create(username, request))
                .build();
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Revoke API key", description = "Admin-only. Immediately revokes an existing API key.")
    @APIResponse(responseCode = "204", description = "API key revoked")
    @APIResponse(responseCode = "404", description = "API key not found")
    @APIResponse(responseCode = "403", description = "Admin role required")
    public Response revoke(@PathParam("id") Long id) {
        return apiKeyService.revoke(id)
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("error", "api key not found"))
                        .build();
    }
}
