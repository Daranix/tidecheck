package io.tidecheck.api;

import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.scan.ScanOverviewService;
import io.tidecheck.scan.ScanOverviewService.ImageScanOverview;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@Path("/api/scans")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanResource {

    private final ScanJobService jobService;
    private final ScanOverviewService overviewService;
    private final EntityMapper mapper;

    public record ScanRequest(
            @NotNull(message = "Image ID is required") @Positive Long imageId,
            @NotEmpty(message = "At least one scanner is required") List<@NotBlank String> scanners) {
    }

    @GET
    @Path("/overview")
    public List<ImageScanOverview> overview() {
        return overviewService.list();
    }

    @GET
    public Response history(
            @QueryParam("imageId") Long imageId,
            @QueryParam("limit") Integer limit) {
        if (imageId != null && Image.findById(imageId) == null) {
            return notFound("image").build();
        }
        int pageSize = limit == null ? ScanJobService.DEFAULT_HISTORY_LIMIT : limit;
        List<ScanJob> jobs = jobService.history(imageId, pageSize);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(jobs);
        List<JobView> views = jobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
        return Response.ok(views).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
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

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
