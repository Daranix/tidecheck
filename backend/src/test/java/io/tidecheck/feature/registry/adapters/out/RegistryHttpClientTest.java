package io.tidecheck.feature.registry.adapters.out;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RegistryHttpClientTest {

    @Test
    void sendsTheRequestAndReturnsTheBody() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/", exchange -> {
            byte[] body = "{\"repositories\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            RegistryHttpClient client = new RegistryHttpClient();
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v2/"))
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request);

            assertEquals(200, response.statusCode());
            assertEquals("{\"repositories\":[]}", response.body());
        } finally {
            server.stop(0);
        }
    }
}
