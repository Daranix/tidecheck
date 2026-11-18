package io.tidecheck.scanner;

import java.time.Duration;
import java.util.List;

/** Process boundary for scanner binaries and image fetchers; replaceable in tests. */
public interface ScannerProcess {

    ProcessResult run(String executable, List<String> arguments);

    record ProcessResult(int exitCode, byte[] stdout, byte[] stderr) {

        public String stdoutUtf8() {
            return new String(stdout, java.nio.charset.StandardCharsets.UTF_8);
        }

        public String stderrUtf8() {
            return new String(stderr, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    Duration TIMEOUT = Duration.ofMinutes(10);
}
