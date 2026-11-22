package io.tidecheck.api;

import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.scan.ScanLogService;
import io.tidecheck.scan.ScanOverviewService;
import io.tidecheck.scan.ScanOverviewService.ImageScanOverview;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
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
            Long jobId,
            ScanJob.Status status,
            long offset,
            String content,
            boolean finished) {
    }

    public record ScanRequest(
            @NotNull(message = "Image ID is required") @Positive Long imageId,
            @NotEmpty(message = "At least one scanner is required") List<@NotBlank String> scanners) {
    }

    @GET
    @Path("/overview")
    @Operation(summary = "List per-image scan overview", description = "Aggregates scan counts, open finding counts, and the latest job per active image.")
    public PageView<ImageScanOverview> overview(
            @QueryParam("sortBy") String sortBy,
            @QueryParam("sortDir") String sortDir,
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        return PageView.slice(overviewService.list(), page, size);
    }

    @GET
    @Operation(summary = "List scan job history", description = "Returns paginated scan jobs optionally filtered by imageId.")
    public Response history(
            @QueryParam("imageId") Long imageId,
            @QueryParam("limit") Integer limit,
            @QueryParam("sortBy") String sortBy,
            @QueryParam("sortDir") String sortDir,
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        if (imageId != null && Image.findById(imageId) == null) {
            return notFound("image").build();
        }
        int pageSize = limit == null ? ScanJobService.DEFAULT_HISTORY_LIMIT : limit;
        List<ScanJob> jobs = jobService.history(imageId, pageSize, sortBy, sortDir);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(jobs);
        List<JobView> views = jobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
        Integer effectiveSize = size != null ? size : limit;
        return Response.ok(PageView.slice(views, page, effectiveSize)).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Enqueue a vulnerability scan", description = "Queues a scan job for the target image and selected scanners (trivy, grype, syft, dockle) and wakes the dispatcher immediately.")
    public Response enqueue(@Valid ScanRequest request, @Context SecurityContext securityContext) {
        if (request == null) {
            throw new IllegalArgumentException("Scan payload is required");
        }
        String username = securityContext.getUserPrincipal() == null
                ? "user"
                : securityContext.getUserPrincipal().getName();
        ScanJob enqueued = jobService.enqueue(request.imageId(), request.scanners(), username, null);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(List.of(enqueued));
        JobView job = mapper.toJobView(enqueued, imageReferences.get(enqueued.imageId));
        return Response.status(Response.Status.ACCEPTED).entity(job).build();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a scan job by ID")
    public Response get(@PathParam("id") Long id) {
        ScanJob job = ScanJob.findById(id);
        if (job == null) {
            return notFound("scan job").build();
        }
        Map<Long, String> imageReferences = jobService.imageReferencesFor(List.of(job));
        return Response.ok(mapper.toJobView(job, imageReferences.get(job.imageId))).build();
    }

    @GET
    @Path("/{id}/logs")
    @Operation(summary = "Tail scan job terminal logs", description = "Reads incremental scanner log output starting from the supplied byte offset.")
    public Response logs(
            @PathParam("id") Long id,
            @QueryParam("offset") @DefaultValue("0") long offset) {
        ScanJob job = ScanJob.findById(id);
        if (job == null) {
            return notFound("scan job").build();
        }
        ScanLogService.LogChunk chunk = logService.readFrom(id, offset);
        boolean finished = job.status == ScanJob.Status.COMPLETED || job.status == ScanJob.Status.FAILED;
        return Response.ok(new ScanLogsView(id, job.status, chunk.offset(), chunk.content(), finished)).build();
    }

    @DELETE
    public Response clearHistory(@QueryParam("imageId") @NotNull @Positive Long imageId) {
        if (Image.findById(imageId) == null) {
            return notFound("image").build();
        }
        List<Long> deletedIds = jobService.clearFinishedForImage(imageId);
        for (Long jobId : deletedIds) {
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
