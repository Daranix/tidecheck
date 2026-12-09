package io.tidecheck.feature.reporting.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything the report needs from the persisted state of one scan job. */
public record ScanReportSource(
        UUID scanJobId,
        String imageReference,
        String imageDigest,
        String scanStatus,
        List<String> scanners,
        String triggeredBy,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        boolean rawReportAvailable,
        List<ReportFinding> findings) {

    public ScanReportSource {
        scanners = scanners == null ? List.of() : List.copyOf(scanners);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
