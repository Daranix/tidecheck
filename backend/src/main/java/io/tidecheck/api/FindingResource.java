package io.tidecheck.api;

import io.tidecheck.domain.Finding;
import io.tidecheck.triage.TriageService;
import io.tidecheck.triage.TriageService.FindingView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@Path("/api/findings")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class FindingResource {

    private final TriageService triageService;

    public record StatusRequest(@NotBlank(message = "status is required") String status) {
    }

    @GET
    public PageView<FindingView> search(
            @QueryParam("severity") String severity,
            @QueryParam("status") String status,
            @QueryParam("imageId") Long imageId,
            @QueryParam("q") String q,
            @QueryParam("sortBy") String sortBy,
            @QueryParam("sortDir") String sortDir,
            @QueryParam("page") Integer page,
            @QueryParam("size") Integer size) {
        return triageService.searchPage(
                parseSeverity(severity), parseStatus(status), imageId, sortBy, sortDir, page, size);
    }

    @PATCH
    @Path("/{id}/status")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response setStatus(@PathParam("id") Long id, @Valid StatusRequest request) {
        if (request == null || request.status() == null || request.status().isBlank()) {
            throw new IllegalArgumentException("status is required");
        }
        Finding.Status nextStatus = parseStatus(request.status());
        return triageService.setStatus(id, nextStatus)
                ? Response.noContent().build()
                : Response.status(Response.Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("error", "finding not found"))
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

    private static Finding.Status parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Finding.Status.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown status: " + value, exception);
        }
    }
}
