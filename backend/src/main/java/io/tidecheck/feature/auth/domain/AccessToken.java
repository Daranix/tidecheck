package io.tidecheck.feature.auth.domain;

import java.time.Instant;

public record AccessToken(
        String username, AuthSource source, int sessionEpoch, String jtid, Instant expiresAt) {
}
