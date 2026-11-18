package io.tidecheck.api;

import io.tidecheck.image.ImageService;
import io.tidecheck.image.ImageService.ImageView;
import io.tidecheck.image.ImageService.RegisterImage;
import jakarta.inject.Inject;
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
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

@Path("/api/images")
@Produces(MediaType.APPLICATION_JSON)
public class ImageResource {

    private final ImageService imageService;

    @Inject
    public ImageResource(ImageService imageService) {
        this.imageService = imageService;
    }

    @GET
    public List<ImageView> list() {
        return imageService.list();
    }

    @POST
    public Response register(RegisterImage request) {
        return Response.status(Response.Status.CREATED)
                .entity(imageService.register(request))
                .build();
    }

    @POST
    @Path("/pull")
    public Response pull(RegisterImage request) {
        return register(request);
    }

    @POST
    @Path("/import")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    public Response importArchive(
            InputStream payload,
            @QueryParam("reference") String reference,
            @QueryParam("architecture") String architecture) throws IOException {
        java.nio.file.Path archive = Files.createTempFile("tidecheck-import-", ".tar");
        try {
            Files.copy(payload, archive, StandardCopyOption.REPLACE_EXISTING);
            return Response.status(Response.Status.CREATED)
                    .entity(imageService.importArchive(archive, reference, architecture))
                    .build();
        } finally {
            Files.deleteIfExists(archive);
        }
    }

    @GET
    @Path("/{id}")
    public Response get(@PathParam("id") Long id) {
        return imageService.find(id)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("image").build());
    }

    @DELETE
    @Path("/{id}")
    public Response delete(@PathParam("id") Long id) {
        return imageService.delete(id)
                ? Response.noContent().build()
                : notFound("image").build();
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
