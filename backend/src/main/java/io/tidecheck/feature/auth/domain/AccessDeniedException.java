package io.tidecheck.feature.auth.domain;

/** Thrown by the access interceptors and mapped to a 403 JSON response. */
public class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String message) {
        super(message);
    }
}
