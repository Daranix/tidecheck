package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.CreatedApiKeyView;
import java.util.UUID;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.application.ApiKeyService;
import io.tidecheck.feature.auth.domain.ApiKeyView;
import io.tidecheck.feature.auth.domain.CreateApiKeyRequest;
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
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * PAT-style API key management. Any authenticated account manages its own keys; administrators
 * can list and revoke every key.
 */
@Path("/api/api-keys")
@Tag(name = "API Keys")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ApiKeyResource {

    private final ApiKeyService apiKeyService;

    @GET
    @Operation(summary = "List API keys", description = "Returns the caller's keys; administrators see every key. Secrets are never exposed.")
    @APIResponse(responseCode = "200", description = "List of API key records", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ApiKeyView[].class)))
    public List<ApiKeyView> list(@Context SecurityContext securityContext) {
        return isAdmin(securityContext)
                ? apiKeyService.listAll()
                : apiKeyService.listForUser(principalName(securityContext));
    }

    @GET
    @Path("/scopes")
    @Operation(summary = "List assignable scopes", description = "Scope catalog a PAT can request. Admin-only scopes still require an administrator owner.")
    @APIResponse(responseCode = "200", description = "Scope values")
    public List<String> scopes() {
        return ApiScope.catalog();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create API key", description = "Creates a PAT owned by the caller with the requested scopes and returns the plaintext tc_... secret once.")
    @APIResponse(responseCode = "201", description = "API key created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CreatedApiKeyView.class)))
    @APIResponse(responseCode = "400", description = "Validation failed")
    public Response create(
            @Valid CreateApiKeyRequest request,
            @Context SecurityContext securityContext) {
        return Response.status(Response.Status.CREATED)
                .entity(apiKeyService.create(principalName(securityContext), request))
                .build();
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Revoke API key", description = "Revokes one of the caller's keys; administrators can revoke any key.")
    @APIResponse(responseCode = "204", description = "API key revoked")
    @APIResponse(responseCode = "404", description = "API key not found for the caller")
    public Response revoke(@PathParam("id") UUID id, @Context SecurityContext securityContext) {
        return apiKeyService.revoke(id, principalName(securityContext), isAdmin(securityContext))
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("error", "api key not found"))
                        .build();
    }

    private static boolean isAdmin(SecurityContext securityContext) {
        return securityContext != null && securityContext.isUserInRole("ADMIN");
    }

    private static String principalName(SecurityContext securityContext) {
        if (securityContext == null || securityContext.getUserPrincipal() == null) {
            return "";
        }
        return securityContext.getUserPrincipal().getName();
    }
}
