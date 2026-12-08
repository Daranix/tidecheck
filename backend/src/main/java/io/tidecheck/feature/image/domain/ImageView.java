package io.tidecheck.feature.image.domain;

import io.tidecheck.domain.Image;
import java.time.Instant;
import java.util.UUID;

public record ImageView(
        UUID id,
        String reference,
        String digest,
        Image.SourceType sourceType,
        String architecture,
        Long sizeBytes,
        Image.Status status,
        Instant createdAt) {
}
