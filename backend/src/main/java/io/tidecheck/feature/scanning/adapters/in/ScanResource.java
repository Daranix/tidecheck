package io.tidecheck.feature.scanning.adapters.in;

import io.tidecheck.feature.scanning.domain.LogChunk;
import java.util.UUID;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.application.ScanLogService;
import io.tidecheck.feature.scanning.application.ScanOverviewService;
import io.tidecheck.feature.scanning.domain.ImageScanOverview;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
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

@Path("/api/scans")
@Tag(name = "Scans")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanResource {

    private final ScanJobService jobService;
    private final ScanOverviewService overviewService;
    private final ScanLogService logService;
    private final EntityMapper mapper;

    public record ScanLogsView(
            UUID jobId,
            ScanJob.Status status,
            long offset,
            String content,
            boolean finished) {
    }

    public record ScanHistoryView(
            List<JobView> items,
            long totalItems,
            int totalPages,
            int page,
            int size) {
    }

    public record ScanRequest(
            @NotNull(message = "Image ID is required") UUID imageId,
            @NotEmpty(message = "At least one scanner is required") List<@NotBlank String> scanners) {
    }

    @GET
    @Path("/overview")
    @Operation(summary = "List per-image scan overview", description = "Aggregates scan counts, open finding counts, and the latest job per active image.")
    public PageView<ImageScanOverview> overview(@BeanParam @Valid PageQueryParams query) {
        return PageView.slice(overviewService.list(), query.page(), query.size());
    }

    @GET
    @Operation(summary = "List scan job history", description = "Returns paginated scan jobs optionally filtered by imageId.")
    @APIResponse(responseCode = "200", description = "Paginated scan jobs", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ScanHistoryView.class)))
    @APIResponse(responseCode = "404", description = "Target image not found")
    public Response history(
            @QueryParam("imageId") UUID imageId,
            @QueryParam("limit") Integer limit,
            @BeanParam @Valid PageQueryParams query) {
        if (imageId != null && Image.findById(imageId) == null) {
            return notFound("image").build();
        }
        Integer requestedSize = query.size() != null
                ? query.size()
                : (limit == null ? null : limit);
        PageView<ScanJob> page = jobService.historyPage(
                imageId, query.page(), requestedSize, query.sortBy(), query.sortDir());
        Map<UUID, String> imageReferences = jobService.imageReferencesFor(page.items());
        List<JobView> views = page.items().stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
        return Response.ok(PageView.of(views, page.totalItems(), page.page(), page.size())).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Enqueue a vulnerability scan", description = "Queues a scan job for the target image and selected scanners (trivy, grype, syft, dockle) and wakes the dispatcher immediately.")
    @APIResponse(responseCode = "202", description = "Scan accepted", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = JobView.class)))
    @APIResponse(responseCode = "400", description = "Invalid scan request")
    @APIResponse(responseCode = "404", description = "Target image not found")
    public Response enqueue(@Valid ScanRequest request, @Context SecurityContext securityContext) {
        if (request == null) {
            throw new IllegalArgumentException("Scan payload is required");
        }
        String username = securityContext.getUserPrincipal() == null
                ? "user"
                : securityContext.getUserPrincipal().getName();
        ScanJob enqueued = jobService.enqueue(request.imageId(), request.scanners(), username, null);
        Map<UUID, String> imageReferences = jobService.imageReferencesFor(List.of(enqueued));
        JobView job = mapper.toJobView(enqueued, imageReferences.get(enqueued.imageId));
        return Response.status(Response.Status.ACCEPTED).entity(job).build();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a scan job by ID")
    @APIResponse(responseCode = "200", description = "Scan job details", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = JobView.class)))
    @APIResponse(responseCode = "404", description = "Scan job not found")
    public Response get(@PathParam("id") UUID id) {
        ScanJob job = ScanJob.findById(id);
        if (job == null) {
            return notFound("scan job").build();
        }
        Map<UUID, String> imageReferences = jobService.imageReferencesFor(List.of(job));
        return Response.ok(mapper.toJobView(job, imageReferences.get(job.imageId))).build();
    }

    @GET
    @Path("/{id}/logs")
    @Operation(summary = "Tail scan job terminal logs", description = "Reads incremental scanner log output starting from the supplied byte offset.")
    @APIResponse(responseCode = "200", description = "Incremental scan logs", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ScanLogsView.class)))
    @APIResponse(responseCode = "404", description = "Scan job not found")
    public Response logs(
            @PathParam("id") UUID id,
            @QueryParam("offset") @DefaultValue("0") long offset) {
        ScanJob job = ScanJob.findById(id);
        if (job == null) {
            return notFound("scan job").build();
        }
        LogChunk chunk = logService.readFrom(id, offset);
        boolean finished = job.status == ScanJob.Status.COMPLETED || job.status == ScanJob.Status.FAILED;
        return Response.ok(new ScanLogsView(id, job.status, chunk.offset(), chunk.content(), finished)).build();
    }

    @DELETE
    @APIResponse(responseCode = "200", description = "Scan history cleared", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = java.util.Map.class)))
    public Response clearHistory(@QueryParam("imageId") @NotNull UUID imageId) {
        if (Image.findById(imageId) == null) {
            return notFound("image").build();
        }
        List<UUID> deletedIds = jobService.clearFinishedForImage(imageId);
        for (UUID jobId : deletedIds) {
            logService.delete(jobId);
        }
        return Response.ok(Map.of("deleted", deletedIds.size())).build();
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
