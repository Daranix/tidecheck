package io.tidecheck.feature.scanning.ports.out;

import java.util.Optional;

/** Resolves a scanner adapter by name without exposing the registry implementation. */
public interface ScannerResolver {

    Optional<Scanner> get(String name);
}
