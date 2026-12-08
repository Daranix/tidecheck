package io.tidecheck.ai;

public final class FindingNotFoundException extends RuntimeException {

    public FindingNotFoundException() {
        super("finding not found");
    }
}
