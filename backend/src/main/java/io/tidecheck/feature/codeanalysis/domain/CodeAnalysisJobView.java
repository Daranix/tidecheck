package io.tidecheck.feature.codeanalysis.domain;

import io.tidecheck.domain.CodeAnalysisJob;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record CodeAnalysisJobView(
        UUID id,
        CodeAnalysisJob.Status status,
        String branch,
        String commit,
        Instant startedAt,
        Instant finishedAt,
        String errorMessage,
        Map<String, Integer> findingCounts) {
}
