package io.tidecheck.feature.auth.domain;

import io.tidecheck.domain.User;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UserView(
        UUID id,
        String username,
        String displayName,
        String email,
        User.Role role,
        User.Status status,
        boolean hasPassword,
        List<String> authSources,
        Instant lastLoginAt,
        Instant createdAt,
        Instant updatedAt) {
}
