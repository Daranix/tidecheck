package io.tidecheck.feature.scanning.domain;

import java.util.UUID;
/**
 * Fired inside the scan enqueue transaction; Quartz execution is triggered after commit.
 *
 * @param jobId newly persisted scan job ID
 */
public record ScanQueued(UUID jobId) {
}
