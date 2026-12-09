package io.tidecheck.feature.reporting.application;

import java.util.UUID;

/** Raised when the requested scan job or code analysis job does not exist. */
public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException(UUID scanJobId) {
        this("Scan job", scanJobId);
    }

    public ReportNotFoundException(String subject, UUID id) {
        super(subject + " not found: " + id);
    }
}
