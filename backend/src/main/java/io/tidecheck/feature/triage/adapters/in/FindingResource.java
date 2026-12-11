package io.tidecheck.feature.triage.adapters.in;

import io.tidecheck.ai.AiNotConfiguredException;
import io.tidecheck.ai.FindingNotFoundException;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.smallrye.common.annotation.Blocking;
import io.tidecheck.ai.FindingExplanationService;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.api.PageView;
import io.tidecheck.api.TriageRequest;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.application.TriageUseCase;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Inbound REST adapter of the triage context. */
@Path("/api/findings")
@Tag(name = "Findings")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class FindingResource {

    private final TriageUseCase triage;
    private final FindingExplanationService explanationService;

    @GET
    @Operation(summary = "Search vulnerability findings", description = "Filters normalized findings by severity, ignored flag, imageId, scanJobId, or keyword q.")
    public PageView<FindingView> search(
            @QueryParam("severity") String severity,
            @QueryParam("ignored") Boolean ignored,
            @QueryParam("imageId") UUID imageId,
            @QueryParam("scanJobId") UUID scanJobId,
            @QueryParam("q") String q,
            @BeanParam @Valid PageQueryParams query) {
        int pageNumber = query.page() == null ? 1 : Math.max(1, query.page());
        int pageSize = query.size() == null ? 100 : Math.max(1, Math.min(500, query.size()));
        FindingPage page = triage.searchPage(
                parseSeverity(severity),
                ignored,
                imageId,
                scanJobId,
                q,
                query.sortBy(),
                query.sortDir(),
                pageNumber,
                pageSize);
        return PageView.of(page.items(), page.totalItems(), pageNumber, pageSize);
    }

    @GET
    @Path("/summary")
    @Operation(summary = "Summarize vulnerability findings", description = "Severity counts and top affected components over the whole filtered set, never a single page.")
    public FindingAggregate summary(
            @QueryParam("severity") String severity,
            @QueryParam("ignored") Boolean ignored,
            @QueryParam("imageId") UUID imageId,
            @QueryParam("scanJobId") UUID scanJobId,
            @QueryParam("q") String q) {
        return triage.summarize(parseSeverity(severity), ignored, imageId, scanJobId, q);
    }

    @PATCH
    @Path("/{id}/triage")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update finding triage", description = "Marks a finding as ignored and/or stores an optional note justifying it.")
    @APIResponse(responseCode = "204", description = "Triage updated")
    @APIResponse(responseCode = "404", description = "Finding not found")
    public Response updateTriage(@PathParam("id") UUID id, @Valid TriageRequest request) {
        if (request == null || request.isEmpty()) {
            throw new IllegalArgumentException("ignored or note is required");
        }
        return triage.updateTriage(id, request.ignored(), request.note())
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("error", "finding not found"))
                        .build();
    }

    @POST
    @Path("/{id}/explain")
    @Blocking
    @Produces("text/plain; charset=utf-8")
    @Operation(summary = "Stream AI remediation explanation for a finding")
    @APIResponse(responseCode = "200", description = "Plain-text remediation stream", content = @Content(mediaType = "text/plain"))
    @APIResponse(responseCode = "404", description = "Finding not found")
    @APIResponse(responseCode = "409", description = "AI provider is not configured")
    @APIResponse(responseCode = "502", description = "AI provider request failed")
    public Response explain(@PathParam("id") UUID id) {
        try {
            StreamingOutput output = explanationService.prepareExplanation(id);
            return Response.ok(output, "text/plain; charset=utf-8").build();
        } catch (FindingNotFoundException exception) {
            return Response.status(Response.Status.NOT_FOUND)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "finding not found"))
                    .build();
        } catch (AiNotConfiguredException exception) {
            return Response.status(Response.Status.CONFLICT)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "ai provider is not configured"))
                    .build();
        } catch (UpstreamAiClient.UpstreamException | IllegalArgumentException exception) {
            return Response.status(Response.Status.BAD_GATEWAY)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "ai provider request failed"))
                    .build();
        }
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
