package io.tidecheck.feature.reporting.adapters.in;

import io.tidecheck.feature.reporting.application.CodeReportUseCase;
import io.tidecheck.feature.reporting.application.ReportNotFoundException;
import io.tidecheck.feature.reporting.domain.ReportType;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Inbound REST adapter: on-demand PDF reports for a code analysis job. */
@Path("/api/code-repositories")
@Tag(name = "Reports")
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeReportResource {

    private final CodeReportUseCase reports;

    @GET
    @Path("/{id}/code-analysis/{jobId}/report")
    @Produces("application/pdf")
    @Operation(
            summary = "Download a PDF report for a code analysis job",
            description = "Renders the persisted Semgrep findings of one analysis as an executive, technical or combined PDF report.")
    @APIResponse(responseCode = "200", description = "PDF report")
    @APIResponse(responseCode = "400", description = "Unknown report type")
    @APIResponse(responseCode = "404", description = "Code analysis job not found")
    public Response report(
            @PathParam("id") UUID id,
            @PathParam("jobId") UUID jobId,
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
            byte[] pdf = reports.renderCodeAnalysis(id, jobId, reportType, ReportResource.resolveLocale(locale));
            String filename = "tidecheck-code-" + reportType.wireValue() + "-report-" + jobId + ".pdf";
            return Response.ok(pdf, "application/pdf")
                    .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                    .build();
        } catch (ReportNotFoundException exception) {
            return Response.status(Response.Status.NOT_FOUND)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("error", "code analysis job not found"))
                    .build();
        }
    }
}
