package io.tidecheck.feature.image.adapters.in;

import java.util.UUID;
import io.tidecheck.api.PageView;
import io.tidecheck.api.PageQueryParams;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.image.application.ImageService.ImageView;
import io.tidecheck.feature.image.application.ImageService.RegisterImage;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/images")
@Tag(name = "Images")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ImageResource {

    private static final long MAX_ARCHIVE_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int COPY_BUFFER_SIZE = 8192;

    private final ImageService imageService;

    @GET
    @Operation(summary = "List tracked container images", description = "Returns paginated active tracked container images.")
    public PageView<ImageView> list(
            @BeanParam @Valid PageQueryParams query,
            @QueryParam("registryId") UUID registryId) {
        return imageService.listPage(
                query.sortBy(), query.sortDir(), query.page(), query.size(), registryId);
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Register a container image", description = "Registers a registry container image reference for scanning and scheduling.")
    @APIResponse(responseCode = "201", description = "Image registered", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageView.class)))
    @APIResponse(responseCode = "400", description = "Invalid image reference")
    public Response register(@Valid RegisterImage request) {
        return Response.status(Response.Status.CREATED)
                .entity(imageService.register(request))
                .build();
    }

    @POST
    @Path("/pull")
    @Consumes(MediaType.APPLICATION_JSON)
    @APIResponse(responseCode = "201", description = "Image registered", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageView.class)))
    @APIResponse(responseCode = "400", description = "Invalid image reference")
    public Response pull(@Valid RegisterImage request) {
        return register(request);
    }

    @POST
    @Path("/import")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @APIResponse(responseCode = "201", description = "Archive imported", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageView.class)))
    @APIResponse(responseCode = "400", description = "Invalid archive or image metadata")
    public Response importArchive(
            InputStream payload,
            @QueryParam("reference") String reference,
            @QueryParam("architecture") String architecture) throws IOException {
        if (payload == null) {
            throw new IllegalArgumentException("Archive payload is required");
        }
        java.nio.file.Path archive = Files.createTempFile("tidecheck-import-", ".tar");
        try {
            copyBounded(payload, archive, MAX_ARCHIVE_BYTES);
            return Response.status(Response.Status.CREATED)
                    .entity(imageService.importArchive(archive, reference, architecture))
                    .build();
        } finally {
            Files.deleteIfExists(archive);
        }
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get tracked image details")
    @APIResponse(responseCode = "200", description = "Image details", content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageView.class)))
    @APIResponse(responseCode = "404", description = "Image not found")
    public Response get(@PathParam("id") UUID id) {
        return imageService.find(id)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("image").build());
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a tracked image")
    @APIResponse(responseCode = "204", description = "Image deleted")
    @APIResponse(responseCode = "404", description = "Image not found")
    public Response delete(@PathParam("id") UUID id) {
        return imageService.delete(id)
                ? Response.noContent().build()
                : notFound("image").build();
    }

    private static void copyBounded(InputStream source, java.nio.file.Path target, long maxBytes)
            throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_SIZE];
        long total = 0L;
        try (OutputStream out = Files.newOutputStream(target)) {
            int read;
            while ((read = source.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IllegalArgumentException("Archive exceeds maximum supported size");
                }
                out.write(buffer, 0, read);
            }
        }
        if (total == 0L) {
            throw new IllegalArgumentException("Archive payload must not be empty");
        }
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
