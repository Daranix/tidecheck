package io.tidecheck.feature.registry.domain;

public record ValidationView(boolean valid, String message, String credentialFingerprint) {
}
