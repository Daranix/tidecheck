package io.tidecheck.codeanalysis;

import io.tidecheck.scanner.ScannerProcess;
import io.tidecheck.scanner.ScannerProcess.ProcessResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class GitSourceCheckout {

    private final ScannerProcess process;
    private final Duration timeout;

    @Inject
    public GitSourceCheckout(
            ScannerProcess process,
            @ConfigProperty(name = "tidecheck.code-analysis.timeout", defaultValue = "PT10M")
                    Duration timeout) {
        this.process = process;
        this.timeout = timeout;
    }

    public Checkout checkout(String url, String branch, String credential) {
        Path directory;
        try {
            directory = Files.createTempDirectory("tidecheck-code-analysis-");
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to create Git checkout directory", exception);
        }

        try {
            Map<String, String> environment = gitEnvironment(url, credential);
            ProcessResult clone = process.run(
                    "git",
                    List.of("clone", "--depth=1", "--single-branch", "--branch", branch, "--", url,
                            directory.toString()),
                    environment,
                    null,
                    timeout);
            if (clone.exitCode() != 0) {
                throw new IllegalStateException("git clone exited with code " + clone.exitCode());
            }
            ProcessResult revision = process.run(
                    "git",
                    List.of("-C", directory.toString(), "rev-parse", "HEAD"),
                    environment,
                    null,
                    timeout);
            if (revision.exitCode() != 0) {
                throw new IllegalStateException("git rev-parse exited with code " + revision.exitCode());
            }
            String commit = revision.stdoutUtf8().trim();
            if (commit.isBlank() || commit.length() > 128) {
                throw new IllegalStateException("git returned an invalid commit identifier");
            }
            return new Checkout(directory, commit);
        } catch (RuntimeException exception) {
            deleteDirectory(directory);
            throw exception;
        }
    }

    private static Map<String, String> gitEnvironment(String url, String credential) {
        String scheme;
        try {
            scheme = URI.create(url).getScheme();
        } catch (IllegalArgumentException exception) {
            return Map.of();
        }
        if (credential == null || credential.isBlank()
                || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            return Map.of();
        }
        String username = "x-access-token";
        String password = credential;
        int separator = credential.indexOf(':');
        if (separator > 0) {
            username = credential.substring(0, separator);
            password = credential.substring(separator + 1);
        }
        String basic = Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
        Map<String, String> environment = new HashMap<>();
        environment.put("GIT_CONFIG_COUNT", "1");
        environment.put("GIT_CONFIG_KEY_0", "http." + url + ".extraHeader");
        environment.put("GIT_CONFIG_VALUE_0", "Authorization: Basic " + basic);
        return Map.copyOf(environment);
    }

    private static void deleteDirectory(Path directory) {
        try (var paths = Files.walk(directory)) {
            paths.sorted((left, right) -> right.compareTo(left))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException exception) {
                            throw new IllegalStateException("Unable to remove Git checkout directory", exception);
                        }
                    });
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to remove Git checkout directory", exception);
        }
    }

    public record Checkout(Path directory, String commit) implements AutoCloseable {
        @Override
        public void close() {
            deleteDirectory(directory);
        }
    }
}
