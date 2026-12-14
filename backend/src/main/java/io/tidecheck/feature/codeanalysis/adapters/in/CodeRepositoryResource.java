package io.tidecheck.feature.codeanalysis.adapters.in;

import io.smallrye.common.annotation.Blocking;
import io.tidecheck.ai.AiNotConfiguredException;
import io.tidecheck.feature.codeanalysis.application.RepoAiAuditService;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoryNotFoundException;
import io.tidecheck.feature.codeanalysis.domain.GitConnectivity;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditRequest;
import io.tidecheck.feature.codeanalysis.domain.GitConnectivityRequest;
import io.tidecheck.feature.codeanalysis.domain.OldAnalysesView;
import io.tidecheck.feature.codeanalysis.domain.CodeAnalysisFileView;
import java.util.UUID;
import io.tidecheck.api.ErrorResponse;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.feature.codeanalysis.application.CodeAnalysisService;
import io.tidecheck.feature.codeanalysis.domain.CodeAnalysisDetailView;
import io.tidecheck.feature.codeanalysis.domain.CodeAnalysisJobView;
import io.tidecheck.feature.codeanalysis.domain.CodeAnalysisSummaryView;
import io.tidecheck.feature.codeanalysis.application.CodeRepositoryService;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoryView;
import io.tidecheck.feature.codeanalysis.domain.CreateCodeRepository;
import io.tidecheck.domain.CodeRepository;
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
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/code-repositories")
@Tag(name = "Code Repositories")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeRepositoryResource {

    private final CodeRepositoryService codeRepositoryService;
    private final CodeAnalysisService codeAnalysisService;
    private final RepoAiAuditService repoAiAuditService;

    public record CodeAnalysisHistoryView(
            List<CodeAnalysisJobView> items,
            long totalItems,
            int totalPages,
            int page,
            int size) {
    }

    @GET
    @Operation(summary = "List code repository connections")
    public PageView<CodeRepositoryView> list(@BeanParam @Valid PageQueryParams query) {
        return codeRepositoryService.listPage(
                query.sortBy(), query.sortDir(), query.page(), query.size());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create code repository connection")
    @APIResponse(responseCode = "201", description = "Code repository created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeRepositoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code repository configuration")
    public Response create(@Valid CreateCodeRepository request) {
        return Response.status(Response.Status.CREATED)
                .entity(codeRepositoryService.create(request))
                .build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Code repository updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeRepositoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code repository configuration", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Code repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@PathParam("id") UUID id, @Valid CreateCodeRepository request) {
        return codeRepositoryService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("code repository").build());
    }

    @DELETE
    @Path("/{id}")
    @APIResponse(responseCode = "204", description = "Code repository deleted")
    @APIResponse(responseCode = "404", description = "Code repository not found")
    public Response delete(@PathParam("id") UUID id) {
        return codeRepositoryService.delete(id)
                ? Response.noContent().build()
                : notFound("code repository").build();
    }

    @POST
    @Path("/connectivity")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Check Git connectivity and list the remote branches")
    @APIResponse(responseCode = "200", description = "Connectivity result with the advertised branches", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = GitConnectivity.class)))
    @APIResponse(responseCode = "400", description = "Invalid Git URL", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public GitConnectivity checkConnectivity(
            @Valid GitConnectivityRequest request) {
        return codeRepositoryService.checkConnectivity(request);
    }

    @POST
    @Path("/{id}/code-analysis")
    @APIResponse(responseCode = "202", description = "Code analysis queued", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisJobView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code repository configuration", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Code repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response startCodeAnalysis(@PathParam("id") UUID id) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        CodeAnalysisJobView job = codeAnalysisService.start(id);
        return Response.accepted(job).build();
    }

    @GET
    @Path("/{id}/code-analysis")
    @APIResponse(responseCode = "200", description = "Code analysis job history", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisHistoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid pagination parameter", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Code repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisHistory(
            @PathParam("id") UUID id,
            @BeanParam @Valid PageQueryParams query) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        PageView<CodeAnalysisJobView> history =
                codeAnalysisService.list(id, query.page(), query.size());
        return Response.ok(new CodeAnalysisHistoryView(
                history.items(),
                history.totalItems(),
                history.totalPages(),
                history.page(),
                history.size())).build();
    }

    @GET
    @Path("/{id}/code-analysis/summary")
    @Operation(summary = "Latest analysis and source inventory of a code repository")
    @APIResponse(responseCode = "200", description = "Latest analysis, last completed analysis, and the analysed source inventory", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisSummaryView.class)))
    @APIResponse(responseCode = "404", description = "Code repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisSummary(@PathParam("id") UUID id) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        return Response.ok(codeAnalysisService.summary(id)).build();
    }

    @DELETE
    @Path("/{id}/code-analysis/old")
    @Operation(summary = "Delete old analyses, keeping the latest completed run")
    @APIResponse(responseCode = "200", description = "Number of removed analyses", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = OldAnalysesView.class)))
    @APIResponse(responseCode = "404", description = "Code repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response clearOldCodeAnalyses(@PathParam("id") UUID id) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        return Response.ok(new OldAnalysesView(
                codeAnalysisService.deleteOld(id))).build();
    }

    @GET
    @Path("/{id}/code-analysis/{jobId}")
    @APIResponse(responseCode = "200", description = "Code analysis job and findings", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisDetailView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code repository or job identifier", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Code repository or job not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisDetail(
            @PathParam("id") UUID id,
            @PathParam("jobId") UUID jobId) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        CodeAnalysisDetailView detail = codeAnalysisService.find(id, jobId);
        return detail == null
                ? notFound("code analysis job").build()
                : Response.ok(detail).build();
    }

    @GET
    @Path("/{id}/code-analysis/{jobId}/file")
    @Operation(summary = "Whole source of one flagged file with the run's findings")
    @APIResponse(responseCode = "200", description = "Stored source, language, line count and the findings touching the file", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisFileView.class)))
    @APIResponse(responseCode = "404", description = "Code repository, analysis job, or stored file not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisFile(
            @PathParam("id") UUID id,
            @PathParam("jobId") UUID jobId,
            @QueryParam("path") String path) {
        if (CodeRepository.findById(id) == null) {
            return notFound("code repository").build();
        }
        CodeAnalysisFileView file =
                codeAnalysisService.fileContent(id, jobId, path);
        return file == null
                ? notFound("code analysis file").build()
                : Response.ok(file).build();
    }

    @POST
    @Path("/{id}/ai-audit")
    @Blocking
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @Operation(summary = "Stream a single-request whole-repository AI deep audit")
    @APIResponse(responseCode = "200", description = "SSE stream of context metadata and audit Markdown deltas", content = @Content(mediaType = MediaType.SERVER_SENT_EVENTS))
    @APIResponse(responseCode = "400", description = "Invalid audit parameters", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Code repository or linked image not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "409", description = "AI provider is not configured", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response aiAudit(@PathParam("id") UUID id, RepoAuditRequest request) {
        try {
            StreamingOutput output = repoAiAuditService.prepareAudit(id, request);
            return Response.ok(output, MediaType.SERVER_SENT_EVENTS)
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "keep-alive")
                    .header("X-Accel-Buffering", "no")
                    .build();
        } catch (CodeRepositoryNotFoundException exception) {
            return Response.status(Response.Status.NOT_FOUND)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(ErrorResponse.of(exception.getMessage()))
                    .build();
        } catch (AiNotConfiguredException exception) {
            return Response.status(Response.Status.CONFLICT)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(ErrorResponse.of("ai provider is not configured"))
                    .build();
        } catch (IllegalArgumentException exception) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(ErrorResponse.of(exception.getMessage()))
                    .build();
        }
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(ErrorResponse.of(entity + " not found"));
    }
}
