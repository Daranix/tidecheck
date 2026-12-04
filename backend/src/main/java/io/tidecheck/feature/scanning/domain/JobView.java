package io.tidecheck.feature.scanning.domain;

import io.tidecheck.domain.ScanJob;
import java.time.Instant;
import java.util.List;

/** Read model of a scan job shared by the REST, MCP and dashboard adapters. */
public record JobView(
        Long id,
        Long imageId,
        String imageReference,
        Long scheduleId,
        ScanJob.Status status,
        List<String> scanners,
        String triggeredBy,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {
}
