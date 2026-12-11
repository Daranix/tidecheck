package io.tidecheck.feature.scanning.adapters.in;

import io.smallrye.common.annotation.Blocking;
import io.tidecheck.domain.User;
import io.tidecheck.feature.auth.adapters.in.RequiresRole;
import io.tidecheck.feature.auth.adapters.in.RequiresScope;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.scanning.application.ScanSettingsService;
import io.tidecheck.feature.settings.domain.ScanSettingsUpdate;
import io.tidecheck.feature.settings.domain.ScanSettingsView;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.SecurityContext;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/settings/scan")
@Tag(name = "Settings")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanSettingsResource {

    private final ScanSettingsService scanSettingsService;

    @GET
    @Operation(summary = "Read the effective scan worker concurrency and the scan queue")
    public ScanSettingsView read() {
        return scanSettingsService.read();
    }

    @PUT
    @RequiresRole(User.Role.ADMIN)
    @RequiresScope(ApiScope.REST_ADMIN)
    @Blocking
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update scan worker concurrency without a restart (Admin only)")
    public ScanSettingsView update(
            ScanSettingsUpdate request,
            @Context SecurityContext securityContext) {
        return scanSettingsService.update(
                request == null ? null : request.maxConcurrentScans(),
                actor(securityContext));
    }

    private static String actor(SecurityContext securityContext) {
        return securityContext == null || securityContext.getUserPrincipal() == null
                ? "admin"
                : securityContext.getUserPrincipal().getName();
    }
}
