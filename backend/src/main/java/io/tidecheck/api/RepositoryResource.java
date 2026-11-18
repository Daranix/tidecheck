package io.tidecheck.api;

import io.tidecheck.domain.Repository;
import io.tidecheck.registry.RegistryAdapters;
import io.tidecheck.repository.RepositoryService;
import io.tidecheck.repository.RepositoryService.CreateRepository;
import io.tidecheck.repository.RepositoryService.RepositoryView;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@Path("/api/repositories")
@Produces(MediaType.APPLICATION_JSON)
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class RepositoryResource {

    private final RepositoryService repositoryService;
    private final RegistryAdapters registryAdapters;

    @GET
    public List<RepositoryView> list() {
        return repositoryService.list();
    }

    @GET
    @Path("/types")
    public List<Repository.RepositoryType> types() {
        return registryAdapters.types();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response create(@Valid CreateRepository request) {
        return Response.status(Response.Status.CREATED)
                .entity(repositoryService.create(request))
                .build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response update(@PathParam("id") Long id, @Valid CreateRepository request) {
        return repositoryService.update(id, request)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("repository").build());
    }

    @DELETE
    @Path("/{id}")
    public Response delete(@PathParam("id") Long id) {
        return repositoryService.delete(id)
                ? Response.noContent().build()
                : notFound("repository").build();
    }

    @POST
    @Path("/{id}/validate")
    public Response validate(@PathParam("id") Long id) {
        return repositoryService.validate(id)
                .map(view -> Response.ok(view).build())
                .orElseGet(() -> notFound("repository").build());
    }

    private static Response.ResponseBuilder notFound(String entity) {
        return Response.status(Response.Status.NOT_FOUND)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", entity + " not found"));
    }
}
