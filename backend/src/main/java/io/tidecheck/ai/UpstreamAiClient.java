package io.tidecheck.ai;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.tidecheck.feature.settings.application.SettingsService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import lombok.extern.jbosslog.JBossLog;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Minimal JDK {@link HttpClient} wrapper for OpenAI-compatible providers.
 * Never logs authorization headers, API keys, or request/response bodies.
 */
@JBossLog
@ApplicationScoped
public class UpstreamAiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);
    static final Duration DEFAULT_COMPLETION_TIMEOUT = Duration.ofMinutes(10);

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProbeResult(boolean ok, Long latencyMs, String error) {
    }

    public static final class UpstreamException extends RuntimeException {
        public UpstreamException(String message) {
            super(message);
        }

        public UpstreamException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final HttpClient httpClient;
    private final Duration completionTimeout;

    @Inject
    public UpstreamAiClient(
            @ConfigProperty(name = "tidecheck.ai.completion-timeout", defaultValue = "PT10M")
                    Duration completionTimeout) {
        this(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), completionTimeout);
    }

    public UpstreamAiClient() {
        this(DEFAULT_COMPLETION_TIMEOUT);
    }

    UpstreamAiClient(HttpClient httpClient) {
        this(httpClient, DEFAULT_COMPLETION_TIMEOUT);
    }

    UpstreamAiClient(HttpClient httpClient, Duration completionTimeout) {
        this.httpClient = httpClient;
        this.completionTimeout = completionTimeout == null
                        || completionTimeout.isZero()
                        || completionTimeout.isNegative()
                ? DEFAULT_COMPLETION_TIMEOUT
                : completionTimeout;
    }

    public static String normalizeApiKey(String rawKey) {
        if (rawKey == null) {
            return "";
        }
        String trimmed = rawKey.trim();
        while (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            trimmed = trimmed.substring(7).trim();
        }
        return trimmed;
    }

    public ProbeResult probeModels(String endpoint, String apiKey) {
        String normalized;
        try {
            normalized = SettingsService.normalizeAndValidateEndpoint(endpoint);
        } catch (IllegalArgumentException exception) {
            return new ProbeResult(false, null, exception.getMessage());
        }

        URI target = URI.create(normalized + "/models");
        HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .timeout(PROBE_TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        String normalizedKey = normalizeApiKey(apiKey);
        if (!normalizedKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + normalizedKey);
        }

        long startNanos = System.nanoTime();
        try {
            HttpResponse<Void> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.discarding());
            long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return new ProbeResult(true, latencyMs, null);
            }
            return new ProbeResult(false, null, "upstream returned " + response.statusCode());
        } catch (HttpTimeoutException exception) {
            return new ProbeResult(false, null, "upstream request timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new ProbeResult(false, null, "upstream probe interrupted");
        } catch (IOException exception) {
            log.warnf("Upstream AI probe failed for host %s", target.getHost());
            return new ProbeResult(false, null, "unable to reach upstream endpoint");
        }
    }

    public InputStream streamChatCompletion(String endpoint, String apiKey, String jsonBody) {
        String normalized = SettingsService.normalizeAndValidateEndpoint(endpoint);
        URI target = URI.create(normalized + "/chat/completions");
        HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .timeout(completionTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody == null ? "" : jsonBody));
        String normalizedKey = normalizeApiKey(apiKey);
        if (!normalizedKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + normalizedKey);
        }

        try {
            HttpResponse<InputStream> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 400) {
                closeQuietly(response.body());
                log.warnf("Upstream AI completion returned status %d for host %s",
                        response.statusCode(), target.getHost());
                throw new UpstreamException("ai provider request failed");
            }
            return response.body();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new UpstreamException("ai provider request failed", exception);
        } catch (IOException exception) {
            log.warnf("Upstream AI completion transport failed for host %s", target.getHost());
            throw new UpstreamException("ai provider request failed", exception);
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Best-effort cleanup after upstream error status.
            }
        }
    }
}
