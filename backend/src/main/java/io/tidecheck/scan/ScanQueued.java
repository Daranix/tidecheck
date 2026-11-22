package io.tidecheck.scan;

/**
 * Fired inside the scan enqueue transaction; Quartz execution is triggered after commit.
 *
 * @param jobId newly persisted scan job ID
 */
public record ScanQueued(Long jobId) {
}
