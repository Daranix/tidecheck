package io.tidecheck.feature.auth.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ApiKeyView(
        UUID id,
        String name,
        String keyPrefix,
        String createdBy,
        Instant createdAt,
        Instant expiresAt,
        Instant lastUsedAt,
        Instant revokedAt,
        boolean active,
        List<String> scopes) {
}
