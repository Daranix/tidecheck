package io.tidecheck.feature.image.ports.out;

public record FetchResult(String digest, long sizeBytes) {
}
