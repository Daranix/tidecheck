package io.tidecheck.feature.auth.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreatedApiKeyView(
        UUID id,
        String name,
        String keyPrefix,
        String secretKey,
        String createdBy,
        Instant createdAt,
        Instant expiresAt,
        List<String> scopes) {
}
