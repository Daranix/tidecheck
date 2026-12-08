package io.tidecheck.feature.scanning.ports.out;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.nio.file.Path;

/** Process boundary for scanner binaries and image fetchers; replaceable in tests. */
public interface ScannerProcess {

    ProcessResult run(String executable, List<String> arguments);

    default ProcessResult run(String executable, List<String> arguments, Map<String, String> environment) {
        return run(executable, arguments);
    }

    default ProcessResult run(
            String executable, List<String> arguments, Map<String, String> environment, Path workingDirectory) {
        return run(executable, arguments, environment);
    }

    default ProcessResult run(
            String executable,
            List<String> arguments,
            Map<String, String> environment,
            Path workingDirectory,
            Duration timeout) {
        return run(executable, arguments, environment, workingDirectory);
    }

    Duration TIMEOUT = Duration.ofMinutes(10);
}
