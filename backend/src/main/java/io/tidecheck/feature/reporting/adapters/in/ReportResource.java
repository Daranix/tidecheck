package io.tidecheck.feature.reporting.adapters.in;

import io.tidecheck.feature.reporting.application.ReportNotFoundException;
import io.tidecheck.feature.reporting.application.ReportUseCase;
import io.tidecheck.feature.reporting.domain.ReportType;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Inbound REST adapter: on-demand PDF reports for a scan job. */
@Path("/api/scans")
@Tag(name = "Reports")
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ReportResource {

    private final ReportUseCase reports;

    @GET
    @Path("/{id}/report")
    @Produces("application/pdf")
    @Operation(
            summary = "Download a PDF report for a scan job",
            description = "Renders the persisted findings of one scan job as an executive, technical or combined PDF report.")
    @APIResponse(responseCode = "200", description = "PDF report")
    @APIResponse(responseCode = "400", description = "Unknown report type")
    @APIResponse(responseCode = "404", description = "Scan job not found")
    public Response report(
            @PathParam("id") UUID id,
            @QueryParam("type") String type,
            @QueryParam("locale") String locale) {
        ReportType reportType;
        try {
            reportType = ReportType.fromWire(type);
        } catch (IllegalArgumentException exception) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", exception.getMessage()))
                    .build();
        }
        try {
            byte[] pdf = reports.render(id, reportType, resolveLocale(locale));
            String filename = "tidecheck-" + reportType.wireValue() + "-report-" + id + ".pdf";
            return Response.ok(pdf, "application/pdf")
                    .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                    .build();
        } catch (ReportNotFoundException exception) {
            return Response.status(Response.Status.NOT_FOUND)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "scan job not found"))
                    .build();
        }
    }

    static Locale resolveLocale(String value) {
        if (value == null || value.isBlank()) {
            return Locale.ENGLISH;
        }
        Locale parsed = Locale.forLanguageTag(value.trim().replace('_', '-'));
        return "es".equalsIgnoreCase(parsed.getLanguage()) ? Locale.forLanguageTag("es") : Locale.ENGLISH;
    }
}
