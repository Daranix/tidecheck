package io.tidecheck.feature.auth.domain;

public enum SessionRejection {
    UNKNOWN,
    EXPIRED,
    REVOKED,
    REUSED
}
