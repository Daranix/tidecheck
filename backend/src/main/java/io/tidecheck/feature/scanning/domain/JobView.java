package io.tidecheck.feature.scanning.domain;

import java.util.UUID;
import io.tidecheck.domain.ScanJob;
import java.time.Instant;
import java.util.List;

/** Read model of a scan job shared by the REST, MCP and dashboard adapters. */
public record JobView(
        UUID id,
        UUID imageId,
        String imageReference,
        UUID scheduleId,
        ScanJob.Status status,
        boolean partial,
        List<String> scanners,
        String triggeredBy,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {
}
