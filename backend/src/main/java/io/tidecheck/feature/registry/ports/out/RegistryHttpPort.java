package io.tidecheck.feature.registry.ports.out;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** Outbound port for registry HTTP calls, so the application layer does not own the client. */
public interface RegistryHttpPort {

    HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException;
}
