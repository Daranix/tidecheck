package io.tidecheck.feature.codeanalysis.domain;

import io.tidecheck.domain.CodeAnalysisJob;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Vulnerability summary of the newest completed analysis, absent until one succeeds. */
public record LatestAnalysisView(
        UUID jobId,
        CodeAnalysisJob.Status status,
        Instant finishedAt,
        int totalFindings,
        Map<String, Integer> severityCounts) {
}
