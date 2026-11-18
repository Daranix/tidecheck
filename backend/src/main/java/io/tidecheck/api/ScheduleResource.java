package io.tidecheck.api;

import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.scan.ScheduleService;
import io.tidecheck.scan.ScheduleService.CreateSchedule;
import io.tidecheck.scan.ScheduleService.ScheduleView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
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

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScheduleResource {

    private final ScheduleService scheduleService;
    private final ScanJobService jobService;
    private final EntityMapper mapper;

    public record ScanRequest(
            @NotNull(message = "Image ID is required") @Positive Long imageId,
            @NotEmpty(message = "At least one scanner is required") List<@NotBlank String> scanners) {
    }

    @GET
    @Path("/schedules")
    public List<ScheduleView> list() {
        return scheduleService.list();
    }

    @POST
    @Path("/schedules")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response create(@Valid CreateSchedule request) {
        return Response.status(Response.Status.CREATED)
                .entity(scheduleService.create(request))
                .build();
    }

    @PUT
    @Path("/schedules/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response update(@PathParam("id") Long id, @Valid CreateSchedule request) {
        return scheduleService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("schedule").build());
    }

    @DELETE
    @Path("/schedules/{id}")
    public Response delete(@PathParam("id") Long id) {
        return scheduleService.delete(id)
                ? Response.noContent().build()
                : notFound("schedule").build();
    }

    @GET
    @Path("/schedules/{id}/runs")
    public List<JobView> runs(@PathParam("id") Long id) {
        List<ScanJob> jobs = jobService.historyBySchedule(id);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(jobs);
        return jobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
    }

    @POST
    @Path("/scans")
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
