package io.tidecheck.feature.auth.domain;

import io.tidecheck.domain.UserSession;

public record IssuedSession(UserSession session, String refreshToken) {
}
