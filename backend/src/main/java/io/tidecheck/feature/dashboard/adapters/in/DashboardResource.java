package io.tidecheck.feature.dashboard.adapters.in;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.dashboard.application.DashboardService;
import io.tidecheck.feature.dashboard.domain.DashboardView;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Inbound REST adapter of the dashboard context. */
@Path("/api/dashboard")
@Tag(name = "Dashboard")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class DashboardResource {

    private final DashboardService dashboardService;

    @GET
    @Operation(summary = "Get dashboard summary", description = "Returns active image counts, open findings by severity, 24h scan count, recent jobs, and precomputed chart series for the dashboard graphics.")
    public DashboardView summary() {
        return dashboardService.summary();
    }
}
