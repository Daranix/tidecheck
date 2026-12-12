package io.tidecheck.feature.registry.adapters.in;

import io.tidecheck.feature.registry.domain.CatalogResult;
import io.tidecheck.feature.registry.domain.TagsResult;
import io.tidecheck.feature.registry.domain.ValidationView;
import java.util.UUID;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.domain.Image;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.registry.application.ContainerRegistryService;
import io.tidecheck.feature.registry.domain.ContainerRegistryView;
import io.tidecheck.feature.registry.domain.CreateContainerRegistry;
import io.tidecheck.feature.registry.ports.out.RegistryValidatorPort;
import io.tidecheck.feature.registry.application.RegistryCatalogService;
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
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/registries")
@Tag(name = "Container Registries")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ContainerRegistryResource {

    private final ContainerRegistryService registryService;
    private final RegistryValidatorPort registryAdapters;
    private final RegistryCatalogService catalogService;
    private final ImageService imageService;

    public record SyncResult(int discovered, int added, String message) {
    }

    @GET
    @Operation(summary = "List container registry connections")
    public PageView<ContainerRegistryView> list(@BeanParam @Valid PageQueryParams query) {
        return registryService.listPage(
                query.sortBy(), query.sortDir(), query.page(), query.size());
    }

    @GET
    @Path("/types")
    public List<ContainerRegistry.RegistryType> types() {
        return registryAdapters.types();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create container registry connection")
    @APIResponse(responseCode = "201", description = "Registry created", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ContainerRegistryView.class)))
    @APIResponse(responseCode = "400", description = "Invalid registry configuration")
    public Response create(@Valid CreateContainerRegistry request) {
        return Response.status(Response.Status.CREATED)
                .entity(registryService.create(request))
                .build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "200", description = "Registry updated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ContainerRegistryView.class)))
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response update(@PathParam("id") UUID id, @Valid CreateContainerRegistry request) {
        return registryService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("registry").build());
    }

    @DELETE
    @Path("/{id}")
    @APIResponse(responseCode = "204", description = "Registry deleted")
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response delete(@PathParam("id") UUID id) {
        return registryService.delete(id)
                ? Response.noContent().build()
                : notFound("registry").build();
    }

    @POST
    @Path("/{id}/validate")
    @APIResponse(responseCode = "200", description = "Registry validated", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ValidationView.class)))
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response validate(@PathParam("id") UUID id) {
        return registryService.validate(id)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("registry").build());
    }

    @GET
    @Path("/{id}/catalog")
    @APIResponse(responseCode = "200", description = "Discovered untracked images", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = CatalogResult.class)))
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response catalog(@PathParam("id") UUID id) {
        ContainerRegistry registry = ContainerRegistry.findById(id);
        if (registry == null) {
            return notFound("registry").build();
        }
        CatalogResult catalog = catalogService.discover(registry);
        Set<String> existing = activeImageReferences();
        List<String> untracked = catalog.images().stream()
                .filter(ref -> !existing.contains(ref.trim()))
                .toList();
        return Response.ok(new CatalogResult(untracked, catalog.message(), catalog.truncated()))
                .build();
    }

    @GET
    @Path("/{id}/catalog/tags")
    @APIResponse(responseCode = "200", description = "Available image tags", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Map.class)))
    @APIResponse(responseCode = "400", description = "Missing image query parameter")
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response catalogTags(@PathParam("id") UUID id, @QueryParam("image") String image) {
        ContainerRegistry registry = ContainerRegistry.findById(id);
        if (registry == null) {
            return notFound("registry").build();
        }
        if (image == null || image.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "image query parameter is required"))
                    .build();
        }
        TagsResult tags = catalogService.listTags(registry, image);
        return Response.ok(Map.of(
                        "image", image.trim(),
                        "tags", tags.tags(),
                        "truncated", tags.truncated()))
                .build();
    }

    @POST
    @Path("/{id}/sync")
    @APIResponse(responseCode = "200", description = "Registry catalog synchronized", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = SyncResult.class)))
    @APIResponse(responseCode = "404", description = "Registry not found")
    public Response sync(@PathParam("id") UUID id) {
        ContainerRegistry registry = ContainerRegistry.findById(id);
        if (registry == null) {
            return notFound("registry").build();
        }
        CatalogResult catalog = catalogService.discover(registry);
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
