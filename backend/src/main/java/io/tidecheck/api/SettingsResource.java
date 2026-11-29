package io.tidecheck.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.smallrye.common.annotation.Blocking;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.ai.UpstreamAiClient.ProbeResult;
import io.tidecheck.security.AdminOnly;
import io.tidecheck.settings.SettingsService;
import io.tidecheck.settings.SettingsService.AppSettingsView;
import io.tidecheck.settings.SettingsService.AiProviderUpdate;
import io.tidecheck.settings.SettingsService.GeneralSettingsUpdate;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.io.IOException;
import java.io.InputStream;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/settings")
@Tag(name = "Settings")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class SettingsResource {

    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TestAiRequest(String endpoint, String apiKey, Boolean clearApiKey) {
    }

    @GET
    @Operation(summary = "Read application and AI provider settings")
    public AppSettingsView read() {
        return settingsService.read();
    }

    @PUT
    @Path("/general")
    @AdminOnly
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update general scanner settings (Admin only)")
    public AppSettingsView updateGeneral(
            GeneralSettingsUpdate request,
            @Context SecurityContext securityContext) {
        return settingsService.updateGeneral(request, actor(securityContext));
    }

    @PUT
    @Path("/ai")
    @AdminOnly
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update AI provider settings (Admin only)")
    public AppSettingsView updateAi(
            AiProviderUpdate request,
            @Context SecurityContext securityContext) {
        return settingsService.updateAi(request, actor(securityContext));
    }

    @POST
    @Path("/ai/test")
    @AdminOnly
    @Blocking
    @APIResponse(responseCode = "200", description = "AI provider probe result", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ProbeResult.class)))
    @APIResponse(responseCode = "400", description = "Invalid probe request")
    @APIResponse(responseCode = "403", description = "Admin role required")
    public Response testAi(InputStream bodyStream) {
        TestAiRequest request;
        try {
            request = parseOptionalTestRequest(bodyStream);
        } catch (IOException exception) {
            return Response.ok(new ProbeResult(false, null, "Invalid test request payload")).build();
        }

        String endpoint = request != null && request.endpoint() != null && !request.endpoint().isBlank()
                ? request.endpoint()
                : settingsService.ai().endpoint();
        String apiKey;
        if (request != null && Boolean.TRUE.equals(request.clearApiKey())) {
            apiKey = "";
        } else if (request != null && request.apiKey() != null && !request.apiKey().isBlank()) {
            apiKey = request.apiKey().trim();
        } else {
            apiKey = settingsService.apiKey();
        }

        ProbeResult result = upstreamAiClient.probeModels(endpoint, apiKey);
        return Response.ok(result).build();
    }

    private TestAiRequest parseOptionalTestRequest(InputStream bodyStream) throws IOException {
        if (bodyStream == null) {
            return null;
        }
        byte[] bytes = bodyStream.readAllBytes();
        if (bytes.length == 0) {
            return null;
        }
        return objectMapper.readValue(bytes, TestAiRequest.class);
    }

    private static String actor(SecurityContext securityContext) {
        return securityContext == null || securityContext.getUserPrincipal() == null
                ? "admin"
                : securityContext.getUserPrincipal().getName();
    }
}
