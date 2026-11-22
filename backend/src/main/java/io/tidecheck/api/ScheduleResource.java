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
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api")
@Tag(name = "Schedules")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScheduleResource {

    private final ScheduleService scheduleService;
    private final ScanJobService jobService;
    private final EntityMapper mapper;

    @GET
    @Path("/schedules")
    @Operation(summary = "List recurring UTC cron scan schedules")
    public PageView<ScheduleView> list(
            @QueryParam("sortBy") String sortBy,
            @QueryParam("sortDir") String sortDir,
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        return scheduleService.listPage(sortBy, sortDir, page, size);
    }

    @POST
    @Path("/schedules")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a recurring UTC cron scan schedule")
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
    public PageView<JobView> runs(
            @PathParam("id") Long id,
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        List<ScanJob> jobs = jobService.historyBySchedule(id);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(jobs);
        List<JobView> views = jobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
        return PageView.slice(views, page, size);
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
