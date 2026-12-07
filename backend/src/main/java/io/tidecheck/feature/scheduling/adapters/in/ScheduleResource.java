package io.tidecheck.feature.scheduling.adapters.in;

import java.util.UUID;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scheduling.application.ScheduleService;
import io.tidecheck.feature.scheduling.application.ScheduleService.CreateSchedule;
import io.tidecheck.feature.scheduling.application.ScheduleService.ScheduleView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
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
    public PageView<ScheduleView> list(@BeanParam @Valid PageQueryParams query) {
        return scheduleService.listPage(
                query.sortBy(), query.sortDir(), query.page(), query.size());
    }

    @POST
    @Path("/schedules")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a recurring UTC cron scan schedule")
    @APIResponse(responseCode = "201", description = "Schedule created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ScheduleView.class)))
    @APIResponse(responseCode = "400", description = "Invalid schedule")
    public Response create(@Valid CreateSchedule request) {
        return Response.status(Response.Status.CREATED)
                .entity(scheduleService.create(request))
                .build();
    }

    @PUT
    @Path("/schedules/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Schedule updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ScheduleView.class)))
    @APIResponse(responseCode = "400", description = "Invalid schedule")
    @APIResponse(responseCode = "404", description = "Schedule not found")
    public Response update(@PathParam("id") UUID id, @Valid CreateSchedule request) {
        return scheduleService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("schedule").build());
    }

    @DELETE
    @Path("/schedules/{id}")
    @APIResponse(responseCode = "204", description = "Schedule deleted")
    @APIResponse(responseCode = "404", description = "Schedule not found")
    public Response delete(@PathParam("id") UUID id) {
        return scheduleService.delete(id)
                ? Response.noContent().build()
                : notFound("schedule").build();
    }

    @GET
    @Path("/schedules/{id}/runs")
    public PageView<JobView> runs(
            @PathParam("id") UUID id,
            @BeanParam @Valid PageQueryParams query) {
        List<ScanJob> jobs = jobService.historyBySchedule(id);
        Map<UUID, String> imageReferences = jobService.imageReferencesFor(jobs);
        List<JobView> views = jobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
        return PageView.slice(views, query.page(), query.size());
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
