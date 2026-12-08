package io.tidecheck.feature.auth.domain;

public record OidcClaims(
        String issuer,
        String subject,
        String email,
        boolean emailVerified,
        String preferredUsername,
        String displayName) {
}
