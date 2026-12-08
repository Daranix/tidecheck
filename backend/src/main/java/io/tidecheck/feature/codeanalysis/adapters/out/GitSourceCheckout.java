package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.codeanalysis.ports.out.SourceCheckoutPort;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class GitSourceCheckout implements SourceCheckoutPort {

    private static final Logger LOG = Logger.getLogger(GitSourceCheckout.class);
    private static final int DELETE_ATTEMPTS = 3;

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

    public CheckedOutSource checkout(String url, String branch, String credential) {
        Path directory;
        try {
            directory = Files.createTempDirectory("tidecheck-code-analysis-");
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to create Git checkout directory", exception);
        }

        try {
            Map<String, String> environment = GitProcesses.environment(url, credential);
            ProcessResult clone = process.run(
                    "git",
                    List.of("clone", "--depth=1", "--single-branch", "--branch", branch, "--", url,
                            directory.toString()),
                    environment,
                    null,
                    timeout);
            if (clone.exitCode() != 0) {
                throw new IllegalStateException(GitProcesses.describeFailure("git clone", clone));
            }
            ProcessResult revision = process.run(
                    "git",
                    List.of("-C", directory.toString(), "rev-parse", "HEAD"),
                    environment,
                    null,
                    timeout);
            if (revision.exitCode() != 0) {
                throw new IllegalStateException(GitProcesses.describeFailure("git rev-parse", revision));
            }
            String commit = revision.stdoutUtf8().trim();
            if (commit.isBlank() || commit.length() > 128) {
                throw new IllegalStateException("git returned an invalid commit identifier");
            }
            return new CheckedOutSource(directory, commit);
        } catch (RuntimeException exception) {
            deleteDirectory(directory);
            throw exception;
        }
    }

    /**
     * Best-effort removal of a temporary checkout. A checkout that cannot be removed must never fail
     * the analysis: the scan has already produced its results by the time this runs, and the
     * directory lives under the system temporary directory, so the OS reclaims it later.
     */
    private static void deleteDirectory(Path directory) {
        if (directory == null) {
            return;
        }
        for (int attempt = 1; attempt <= DELETE_ATTEMPTS; attempt++) {
            try {
                deleteRecursively(directory);
                return;
            } catch (NoSuchFileException exception) {
                return;
            } catch (IOException exception) {
                if (attempt == DELETE_ATTEMPTS) {
                    LOG.warnf(exception,
                            "Unable to remove Git checkout directory %s; leaving it to the OS", directory);
                    return;
                }
            }
            // Antivirus and indexer handles release quickly, so a short pause is usually enough.
            if (!pauseBeforeRetry()) {
                LOG.warnf("Interrupted while removing Git checkout directory %s; leaving it to the OS",
                        directory);
                return;
            }
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        List<Path> paths;
        try (var walk = Files.walk(directory)) {
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
        for (Path path : paths) {
            deletePath(path);
        }
    }

    private static void deletePath(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (AccessDeniedException exception) {
            // Git for Windows marks objects as read-only, and a read-only file cannot be deleted there.
            clearReadOnly(path);
            Files.deleteIfExists(path);
        }
    }

    private static void clearReadOnly(Path path) {
        try {
            Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | UnsupportedOperationException exception) {
            // Not a DOS filesystem, or the attribute is not settable; the caller reports the failure.
        }
    }

    private static boolean pauseBeforeRetry() {
        try {
            Thread.sleep(50L);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public record CheckedOutSource(Path directory, String commit) implements Checkout {
        @Override
        public void close() {
            deleteDirectory(directory);
        }
    }
}
