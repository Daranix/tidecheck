package io.tidecheck.feature.codeanalysis.domain;

/** Raised when a requested code repository or linked container image does not exist. */
public final class CodeRepositoryNotFoundException extends RuntimeException {

    public CodeRepositoryNotFoundException(String message) {
        super(message);
    }
}
