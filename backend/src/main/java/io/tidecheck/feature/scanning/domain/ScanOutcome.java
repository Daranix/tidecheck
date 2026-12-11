package io.tidecheck.feature.scanning.domain;

import io.tidecheck.domain.ScanJob;

/**
 * Aggregate of scanner results for one job. Status and the partial flag are both
 * derived from the same counts, so a job can never be COMPLETED with {@code partial}
 * set while a consumer derives a different state: a partial job is always COMPLETED
 * (the UI renders it as PARTIAL) and a job without any successful scanner is FAILED.
 */
public record ScanOutcome(int successful, int failed) {

    public ScanOutcome {
        if (successful < 0 || failed < 0) {
            throw new IllegalArgumentException("Scanner counts cannot be negative");
        }
    }

    /** No scanner produced a result; used when the job fails before scanning completes. */
    public static ScanOutcome none() {
        return new ScanOutcome(0, 0);
    }

    public boolean anySucceeded() {
        return successful > 0;
    }

    public boolean anyFailed() {
        return failed > 0;
    }

    public ScanJob.Status status() {
        return anySucceeded() ? ScanJob.Status.COMPLETED : ScanJob.Status.FAILED;
    }

    public boolean partial() {
        return anySucceeded() && anyFailed();
    }
}
