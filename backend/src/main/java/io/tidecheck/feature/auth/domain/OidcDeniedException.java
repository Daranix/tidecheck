package io.tidecheck.feature.auth.domain;

public final class OidcDeniedException extends RuntimeException {

    private final OidcDenial denial;

    public OidcDeniedException(OidcDenial denial) {
        super(denial.queryValue(), null, false, false);
        this.denial = denial;
    }

    public OidcDenial denial() {
        return denial;
    }
}
