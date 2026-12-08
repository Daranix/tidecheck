package io.tidecheck.feature.scanning.ports.out;

import java.nio.charset.StandardCharsets;

public record ProcessResult(int exitCode, byte[] stdout, byte[] stderr) {

    public String stdoutUtf8() {
        return new String(stdout, StandardCharsets.UTF_8);
    }

    public String stderrUtf8() {
        return new String(stderr, StandardCharsets.UTF_8);
    }
}
