package io.tidecheck.feature.image.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.feature.image.ports.out.ImageFetcher;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Resolves image digests with a pinned skopeo-compatible binary and falls back to the Docker CLI
 * ({@code docker manifest inspect}) when skopeo is missing or fails.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ProcessImageFetcher implements ImageFetcher {

    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final long SIZE_UNAVAILABLE = -1L;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ScannerProcess process;

    @ConfigProperty(name = "tidecheck.image.fetcher")
    private final String executable;

    @Override
    public Result fetch(String reference, String architecture) {
        try {
            return fetchWithSkopeo(reference, architecture);
        } catch (RuntimeException skopeoFailure) {
            try {
                return fetchWithDocker(reference, architecture);
            } catch (RuntimeException dockerFailure) {
                skopeoFailure.addSuppressed(dockerFailure);
                throw skopeoFailure;
            }
        }
    }

    private Result fetchWithSkopeo(String reference, String architecture) {
        List<String> arguments = new ArrayList<>(List.of(
                "inspect", "--override-os", "linux", "--override-arch", architecture, "docker://" + reference));
        ProcessResult result = process.run(executable, arguments);
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Unable to inspect image " + reference + ": "
                    + new String(result.stderr(), StandardCharsets.UTF_8).trim());
        }
        String output = new String(result.stdout(), StandardCharsets.UTF_8);
        Matcher matcher = DIGEST.matcher(output);
        return new Result(matcher.find() ? matcher.group() : null, SIZE_UNAVAILABLE);
    }

    private Result fetchWithDocker(String reference, String architecture) {
        ProcessResult result =
                process.run("docker", List.of("manifest", "inspect", reference));
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Unable to inspect image with Docker " + reference + ": "
                    + new String(result.stderr(), StandardCharsets.UTF_8).trim());
        }
        try {
            JsonNode root = JSON.readTree(result.stdout());
            JsonNode manifests = root.path("manifests");
            if (manifests.isArray()) {
                for (JsonNode entry : manifests) {
                    JsonNode platform = entry.path("platform");
                    if ("linux".equalsIgnoreCase(platform.path("os").asText())
                            && architecture.equalsIgnoreCase(platform.path("architecture").asText())) {
                        return new Result(entry.path("digest").asText(null), SIZE_UNAVAILABLE);
                    }
                }
            }
            JsonNode configDigest = root.path("config").path("digest");
            if (configDigest.isTextual()) {
                return new Result(configDigest.asText(), SIZE_UNAVAILABLE);
            }
            return new Result(null, SIZE_UNAVAILABLE);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to parse docker manifest output", exception);
        }
    }

    @Override
    public Result importArchive(Path archive, String architecture) {
        if (!Files.isRegularFile(archive)) {
            throw new IllegalArgumentException("Archive does not exist: " + archive);
        }
        List<String> arguments = new ArrayList<>(List.of(
                "inspect", "--override-os", "linux", "--override-arch", architecture, "docker-archive:" + archive));
        ProcessResult result = process.run(executable, arguments);
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Unable to inspect archive " + archive + ": "
                    + new String(result.stderr(), StandardCharsets.UTF_8).trim());
        }
        String output = new String(result.stdout(), StandardCharsets.UTF_8);
        Matcher matcher = DIGEST.matcher(output);
        long size;
        try {
            size = Files.size(archive);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read archive size", exception);
        }
        return new Result(matcher.find() ? matcher.group() : null, size);
    }
}
