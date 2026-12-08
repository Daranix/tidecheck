package io.tidecheck.feature.auth.domain;

/** Domain rejection carrying the HTTP family the resource should answer with. */
public final class Rejected extends RuntimeException {

    public enum Kind {
        NOT_FOUND,
        CONFLICT,
        POLICY,
        INVALID
    }

    private final Kind kind;

    public Rejected(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
