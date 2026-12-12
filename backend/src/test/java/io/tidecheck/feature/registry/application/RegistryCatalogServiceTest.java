package io.tidecheck.feature.registry.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.feature.registry.adapters.out.RegistryHttpClient;
import io.tidecheck.feature.registry.domain.CatalogResult;
import io.tidecheck.feature.registry.domain.TagsResult;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RegistryCatalogServiceTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private CatalogResult discover(int repositories, int tagsPerRepository) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String repositoriesJson = IntStream.range(0, repositories)
                .mapToObj(index -> "\"repo" + index + "\"")
                .collect(Collectors.joining(","));
        String tagsJson = IntStream.range(0, tagsPerRepository)
                .mapToObj(index -> "\"tag" + index + "\"")
                .collect(Collectors.joining(","));
        server.createContext("/v2/", exchange -> {
            String body = exchange.getRequestURI().getPath().equals("/v2/_catalog")
                    ? "{\"repositories\":[" + repositoriesJson + "]}"
                    : "{\"tags\":[" + tagsJson + "]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        ContainerRegistry registry = new ContainerRegistry();
        registry.url = "http://127.0.0.1:" + server.getAddress().getPort();
        registry.registryType = ContainerRegistry.RegistryType.GENERIC;
        RegistryCatalogService service =
                new RegistryCatalogService(null, new ObjectMapper(), new RegistryHttpClient());
        return service.discover(registry);
    }

    @Test
    void doesNotFlagTruncationBelowTheCaps() throws Exception {
        CatalogResult result = discover(2, 3);

        assertEquals(6, result.images().size());
        assertFalse(result.truncated());
    }

    @Test
    void flagsTruncationWhenTheRepositoryCapIsReached() throws Exception {
        CatalogResult result = discover(50, 3);

        assertTrue(result.truncated());
    }

    @Test
    void flagsTruncationWhenTheTagCapIsReached() throws Exception {
        CatalogResult result = discover(2, 20);

        assertTrue(result.truncated());
    }

    private TagsResult listTags(int tagCount) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String tagsJson = IntStream.range(0, tagCount)
                .mapToObj(index -> "\"tag" + index + "\"")
                .collect(Collectors.joining(","));
        server.createContext("/v2/", exchange -> {
            byte[] bytes = ("{\"tags\":[" + tagsJson + "]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        ContainerRegistry registry = new ContainerRegistry();
        registry.url = "http://127.0.0.1:" + server.getAddress().getPort();
        registry.registryType = ContainerRegistry.RegistryType.GENERIC;
        RegistryCatalogService service =
                new RegistryCatalogService(null, new ObjectMapper(), new RegistryHttpClient());
        return service.listTags(registry, "repo0");
    }

    @Test
    void doesNotFlagTagTruncationBelowTheCap() throws Exception {
        TagsResult result = listTags(3);

        assertEquals(3, result.tags().size());
        assertFalse(result.truncated());
    }

    @Test
    void flagsTagTruncationAtTheCap() throws Exception {
        TagsResult result = listTags(20);

        assertEquals(20, result.tags().size());
        assertTrue(result.truncated());
    }
}
