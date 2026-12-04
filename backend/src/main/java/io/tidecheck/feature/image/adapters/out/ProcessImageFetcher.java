package io.tidecheck.feature.image.adapters.out;

import io.tidecheck.feature.image.ports.out.ImageFetcher;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Uses a pinned skopeo-compatible binary to resolve image digests. No Docker socket or runtime
 * download is involved.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ProcessImageFetcher implements ImageFetcher {

    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final long SIZE_UNAVAILABLE = -1L;

    private final ScannerProcess process;

    @ConfigProperty(name = "tidecheck.image.fetcher")
    private final String executable;

    @Override
    public Result fetch(String reference, String architecture) {
        List<String> arguments = new ArrayList<>(List.of(
                "inspect", "--override-os", "linux", "--override-arch", architecture, "docker://" + reference));
        ScannerProcess.ProcessResult result = process.run(executable, arguments);
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Unable to inspect image " + reference + ": "
                    + new String(result.stderr(), java.nio.charset.StandardCharsets.UTF_8).trim());
        }
        String output = new String(result.stdout(), java.nio.charset.StandardCharsets.UTF_8);
        Matcher matcher = DIGEST.matcher(output);
        return new Result(matcher.find() ? matcher.group() : null, SIZE_UNAVAILABLE);
    }

    @Override
    public Result importArchive(Path archive, String architecture) {
        if (!Files.isRegularFile(archive)) {
            throw new IllegalArgumentException("Archive does not exist: " + archive);
        }
        List<String> arguments = new ArrayList<>(List.of(
                "inspect", "--override-os", "linux", "--override-arch", architecture, "docker-archive:" + archive));
        ScannerProcess.ProcessResult result = process.run(executable, arguments);
        if (result.exitCode() != 0) {
            throw new IllegalStateException("Unable to inspect archive " + archive + ": "
                    + new String(result.stderr(), java.nio.charset.StandardCharsets.UTF_8).trim());
        }
        String output = new String(result.stdout(), java.nio.charset.StandardCharsets.UTF_8);
        Matcher matcher = DIGEST.matcher(output);
        long size;
        try {
            size = Files.size(archive);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Unable to read archive size", exception);
        }
        return new Result(matcher.find() ? matcher.group() : null, size);
    }
}
