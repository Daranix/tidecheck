package io.tidecheck.feature.dashboard.domain;

/**
 * One scan-status slice. The status is a string because a completed job with a failed
 * scanner is reported as {@code PARTIAL}, an intermediate state that is not part of the
 * persisted {@link io.tidecheck.domain.ScanJob.Status} enum.
 */
public record StatusSlice(String status, long count) {
}
