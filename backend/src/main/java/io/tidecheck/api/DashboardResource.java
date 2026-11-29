package io.tidecheck.api;

import io.tidecheck.dashboard.DashboardService;
import io.tidecheck.dashboard.DashboardService.DashboardView;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/dashboard")
@Tag(name = "Dashboard")
@Produces(MediaType.APPLICATION_JSON)
public class DashboardResource {

    private final DashboardService dashboardService;

    @Inject
    public DashboardResource(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GET
    @Operation(summary = "Get dashboard summary", description = "Returns active image counts, open findings by severity, 24h scan count, recent jobs, and precomputed chart series for the dashboard graphics.")
    public DashboardView summary() {
        return dashboardService.summary();
    }
}
