package io.tidecheck.feature.registry.domain;

import java.util.List;

/** Result of a registry catalog discovery; {@code truncated} is true when a discovery cap was hit. */
public record CatalogResult(List<String> images, String message, boolean truncated) {

    public CatalogResult(List<String> images, String message) {
        this(images, message, false);
    }
}
