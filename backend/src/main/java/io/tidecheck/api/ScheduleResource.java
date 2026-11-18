package io.tidecheck.api;

import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.scan.ScheduleService;
import io.tidecheck.scan.ScheduleService.CreateSchedule;
import io.tidecheck.scan.ScheduleService.ScheduleView;
import jakarta.inject.Inject;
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

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class ScheduleResource {

    private final ScheduleService scheduleService;
    private final ScanJobService jobService;

    @Inject
    public ScheduleResource(ScheduleService scheduleService, ScanJobService jobService) {
        this.scheduleService = scheduleService;
        this.jobService = jobService;
    }

    public record ScanRequest(Long imageId, List<String> scanners) {
    }

    @GET
    @Path("/schedules")
    public List<ScheduleView> list() {
        return scheduleService.list();
    }

    @POST
    @Path("/schedules")
    public Response create(CreateSchedule request) {
        return Response.status(Response.Status.CREATED)
                .entity(scheduleService.create(request))
                .build();
    }

    @PUT
    @Path("/schedules/{id}")
    public Response update(@PathParam("id") Long id, CreateSchedule request) {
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
        return jobService.historyBySchedule(id).stream()
                .map(JobView::from)
                .toList();
    }

    @POST
    @Path("/scans")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response enqueue(ScanRequest request, @Context SecurityContext securityContext) {
        String username = securityContext.getUserPrincipal() == null
                ? "user"
                : securityContext.getUserPrincipal().getName();
        JobView job = JobView.from(jobService.enqueue(
                request.imageId(), request.scanners(), username, null));
        return Response.status(Response.Status.ACCEPTED).entity(job).build();
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
