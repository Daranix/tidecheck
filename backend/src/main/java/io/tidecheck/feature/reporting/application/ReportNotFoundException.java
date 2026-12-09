package io.tidecheck.feature.reporting.application;

import java.util.UUID;

/** Raised when the requested scan job does not exist. */
public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException(UUID scanJobId) {
        super("Scan job not found: " + scanJobId);
    }
}
