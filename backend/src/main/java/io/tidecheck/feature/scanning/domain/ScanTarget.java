package io.tidecheck.feature.scanning.domain;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

public record ScanTarget(
        String reference,
        String architecture,
        Path archivePath,
        Map<String, String> environment) {

    public ScanTarget(String reference, String architecture, Path archivePath) {
        this(reference, architecture, archivePath, Map.of());
    }

    public ScanTarget {
        environment = environment == null ? Map.of() : Map.copyOf(environment);
    }

    public String location() {
        return Optional.ofNullable(archivePath).map(Path::toString).orElse(reference);
    }
}
