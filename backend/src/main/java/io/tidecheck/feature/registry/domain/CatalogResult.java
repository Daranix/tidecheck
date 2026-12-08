package io.tidecheck.feature.registry.domain;

import java.util.List;

public record CatalogResult(List<String> images, String message) {
}
