package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.feature.registry.ports.out.RegistryHttpPort;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.faulttolerance.Timeout;

/**
 * HTTP client shared by registry catalog calls.
 *
 * <p>Registry endpoints are external and flaky: a transient connection failure should be retried
 * and no single call may hang the request thread. Both policies live here so every registry
 * provider gets the same behaviour, and callers keep their own status-code handling.
 */
@ApplicationScoped
public class RegistryHttpClient implements RegistryHttpPort {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @Retry(maxRetries = 2, delay = 250, retryOn = IOException.class)
    @Timeout(value = 20, unit = ChronoUnit.SECONDS)
    public HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
