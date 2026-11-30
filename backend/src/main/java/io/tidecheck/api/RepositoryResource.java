package io.tidecheck.api;

import io.tidecheck.domain.Image;
import io.tidecheck.domain.Repository;
import io.tidecheck.codeanalysis.CodeAnalysisService;
import io.tidecheck.codeanalysis.CodeAnalysisService.CodeAnalysisDetailView;
import io.tidecheck.codeanalysis.CodeAnalysisService.CodeAnalysisJobView;
import io.tidecheck.image.ImageService;
import io.tidecheck.registry.RegistryAdapters;
import io.tidecheck.registry.RegistryCatalogService;
import io.tidecheck.repository.RepositoryService;
import io.tidecheck.repository.RepositoryService.CreateRepository;
import io.tidecheck.repository.RepositoryService.CodeSourceUpdate;
import io.tidecheck.repository.RepositoryService.RepositoryView;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/repositories")
@Tag(name = "Repositories")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class RepositoryResource {

    private final RepositoryService repositoryService;
    private final RegistryAdapters registryAdapters;
    private final RegistryCatalogService catalogService;
    private final ImageService imageService;
    private final CodeAnalysisService codeAnalysisService;

    public record SyncResult(int discovered, int added, String message) {
    }

    public record CodeAnalysisHistoryView(
            List<CodeAnalysisJobView> items,
            long totalItems,
            int totalPages,
            int page,
            int size) {
    }

    @GET
    @Operation(summary = "List container registry connections")
    public PageView<RepositoryView> list(@BeanParam @Valid PageQueryParams query) {
        return repositoryService.listPage(
                query.sortBy(), query.sortDir(), query.page(), query.size());
    }

    @GET
    @Path("/types")
    public List<Repository.RepositoryType> types() {
        return registryAdapters.types();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create container registry connection")
    @APIResponse(responseCode = "201", description = "Repository created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RepositoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid repository configuration")
    public Response create(@Valid CreateRepository request) {
        return Response.status(Response.Status.CREATED)
                .entity(repositoryService.create(request))
                .build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Repository updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RepositoryView.class)))
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response update(@PathParam("id") Long id, @Valid CreateRepository request) {
        return repositoryService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("repository").build());
    }

    @PUT
    @Path("/{id}/code-source")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Code source updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RepositoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code source configuration", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response updateCodeSource(
            @PathParam("id") Long id,
            @Valid CodeSourceUpdate request) {
        return repositoryService.updateCodeSource(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("repository").build());
    }

    @POST
    @Path("/{id}/code-analysis")
    @APIResponse(responseCode = "202", description = "Code analysis queued", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisJobView.class)))
    @APIResponse(responseCode = "400", description = "Invalid code source configuration", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response startCodeAnalysis(@PathParam("id") Long id) {
        if (Repository.findById(id) == null) {
            return notFound("repository").build();
        }
        CodeAnalysisJobView job = codeAnalysisService.start(id);
        return Response.accepted(job).build();
    }

    @GET
    @Path("/{id}/code-analysis")
    @APIResponse(responseCode = "200", description = "Code analysis job history", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisHistoryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid pagination parameter", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Repository not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisHistory(
            @PathParam("id") Long id,
            @BeanParam @Valid PageQueryParams query) {
        if (Repository.findById(id) == null) {
            return notFound("repository").build();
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
    @Path("/{id}/code-analysis/{jobId}")
    @APIResponse(responseCode = "200", description = "Code analysis job and findings", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CodeAnalysisDetailView.class)))
    @APIResponse(responseCode = "400", description = "Invalid repository or job identifier", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    @APIResponse(responseCode = "404", description = "Repository or job not found", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
    public Response codeAnalysisDetail(
            @PathParam("id") Long id,
            @PathParam("jobId") Long jobId) {
        if (Repository.findById(id) == null) {
            return notFound("repository").build();
        }
        CodeAnalysisDetailView detail = codeAnalysisService.find(id, jobId);
        return detail == null
                ? notFound("code analysis job").build()
                : Response.ok(detail).build();
    }

    @DELETE
    @Path("/{id}")
    @APIResponse(responseCode = "204", description = "Repository deleted")
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response delete(@PathParam("id") Long id) {
        return repositoryService.delete(id)
                ? Response.noContent().build()
                : notFound("repository").build();
    }

    @POST
    @Path("/{id}/validate")
    @APIResponse(responseCode = "200", description = "Repository validated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RepositoryView.class)))
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response validate(@PathParam("id") Long id) {
        return repositoryService.validate(id)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("repository").build());
    }

    @GET
    @Path("/{id}/catalog")
    @APIResponse(responseCode = "200", description = "Discovered untracked images", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RegistryCatalogService.CatalogResult.class)))
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response catalog(@PathParam("id") Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return notFound("repository").build();
        }
        RegistryCatalogService.CatalogResult catalog = catalogService.discover(repository);
        Set<String> existing = activeImageReferences();
        List<String> untracked = catalog.images().stream()
                .filter(ref -> !existing.contains(ref.trim()))
                .toList();
        return Response.ok(new RegistryCatalogService.CatalogResult(untracked, catalog.message()))
                .build();
    }

    @GET
    @Path("/{id}/catalog/tags")
    @APIResponse(responseCode = "200", description = "Available image tags", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Map.class)))
    @APIResponse(responseCode = "400", description = "Missing image query parameter")
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response catalogTags(@PathParam("id") Long id, @QueryParam("image") String image) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return notFound("repository").build();
        }
        if (image == null || image.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "image query parameter is required"))
                    .build();
        }
        List<String> tags = catalogService.listTags(repository, image);
        return Response.ok(Map.of("image", image.trim(), "tags", tags)).build();
    }

    @POST
    @Path("/{id}/sync")
    @APIResponse(responseCode = "200", description = "Repository catalog synchronized", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SyncResult.class)))
    @APIResponse(responseCode = "404", description = "Repository not found")
    public Response sync(@PathParam("id") Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return notFound("repository").build();
        }
        RegistryCatalogService.CatalogResult catalog = catalogService.discover(repository);
        Set<String> existing = activeImageReferences();
        int added = 0;
        for (String ref : catalog.images()) {
            if (!existing.contains(ref)) {
                try {
                    imageService.registerDiscovered(ref, "amd64");
                    existing.add(ref);
                    added++;
                } catch (RuntimeException ignored) {
                    // Skip references that fail validation/persistence so other discovered images still sync.
                }
            }
        }
        return Response.ok(new SyncResult(catalog.images().size(), added, catalog.message())).build();
    }

    private static Set<String> activeImageReferences() {
        return Image.<Image>list("status", Image.Status.ACTIVE)
                .stream()
                .map(img -> img.reference)
                .collect(Collectors.toSet());
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
