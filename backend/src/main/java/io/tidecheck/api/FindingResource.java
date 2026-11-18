package io.tidecheck.api;

import io.tidecheck.domain.Finding;
import io.tidecheck.triage.TriageService;
import io.tidecheck.triage.TriageService.FindingView;
import jakarta.inject.Inject;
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

@Path("/api/findings")
@Produces(MediaType.APPLICATION_JSON)
public class FindingResource {

    private final TriageService triageService;

    @Inject
    public FindingResource(TriageService triageService) {
        this.triageService = triageService;
    }

    public record StatusRequest(String status) {
    }

    @GET
    public List<FindingView> search(
            @QueryParam("severity") String severity,
            @QueryParam("status") String status,
            @QueryParam("imageId") Long imageId) {
        return triageService.search(parseSeverity(severity), parseStatus(status), imageId);
    }

    @PATCH
    @Path("/{id}/status")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response setStatus(@PathParam("id") Long id, StatusRequest request) {
        if (request == null || request.status() == null) {
            throw new IllegalArgumentException("status is required");
        }
        return triageService.setStatus(id, parseStatus(request.status()))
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
