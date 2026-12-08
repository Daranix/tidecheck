package io.tidecheck.ai;

public final class AiNotConfiguredException extends RuntimeException {

    public AiNotConfiguredException() {
        super("ai provider is not configured");
    }
}
