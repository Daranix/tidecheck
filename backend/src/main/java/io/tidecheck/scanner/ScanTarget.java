package io.tidecheck.scanner;

import java.nio.file.Path;
import java.util.Optional;

public record ScanTarget(String reference, String architecture, Path archivePath) {

    public String location() {
        return Optional.ofNullable(archivePath).map(Path::toString).orElse(reference);
    }
}
