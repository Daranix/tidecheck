package io.tidecheck.feature.auth.domain;

public enum OidcDenial {
    NOT_PROVISIONED("not_provisioned"),
    ACCOUNT_DISABLED("account_disabled");

    private final String queryValue;

    OidcDenial(String queryValue) {
        this.queryValue = queryValue;
    }

    public String queryValue() {
        return queryValue;
    }
}
