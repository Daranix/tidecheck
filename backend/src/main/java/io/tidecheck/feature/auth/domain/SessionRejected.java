package io.tidecheck.feature.auth.domain;

public class SessionRejected extends RuntimeException {

    private final SessionRejection reason;

    public SessionRejected(SessionRejection reason) {
        super(reason.name());
        this.reason = reason;
    }

    public SessionRejection reason() {
        return reason;
    }
}
