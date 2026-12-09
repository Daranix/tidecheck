package io.tidecheck.feature.codeanalysis.adapters.in;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.api.ErrorResponse;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.api.TriageRequest;
import io.tidecheck.feature.codeanalysis.application.CodeFindingService;
import io.tidecheck.feature.codeanalysis.domain.CodeFindingView;
import io.tidecheck.domain.Finding;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/code-findings")
@Tag(name = "Findings")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeFindingResource {

    private final CodeFindingService codeFindingService;

    @GET
    @Operation(summary = "Search code repository findings")
    @APIResponse(responseCode = "200", description = "Paginated code repository findings", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PageView.class)))
    public PageView<CodeFindingView> search(
            @QueryParam("severity") String severity,
            @QueryParam("ignored") Boolean ignored,
            @QueryParam("codeRepositoryId") UUID codeRepositoryId,
            @QueryParam("q") String query,
            @BeanParam @Valid PageQueryParams page) {
        return codeFindingService.search(
                parseSeverity(severity),
                ignored,
                codeRepositoryId,
                query,
                page.page(),
                page.size());
    }

    @PATCH
    @Path("/{id}/triage")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update code repository finding triage", description = "Marks a finding as ignored and/or stores an optional note justifying it.")
    @APIResponse(responseCode = "204", description = "Triage updated")
    @APIResponse(responseCode = "404", description = "Code finding not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response updateTriage(
            @PathParam("id") UUID id,
            @Valid TriageRequest request) {
        if (request == null || request.isEmpty()) {
            throw new IllegalArgumentException("ignored or note is required");
        }
        return codeFindingService.updateTriage(id, request.ignored(), request.note())
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("error", "code finding not found"))
                        .build();
    }

    private static Finding.Severity parseSeverity(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Finding.Severity.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown severity: " + value, exception);
        }
    }
}
