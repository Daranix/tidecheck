package io.tidecheck.feature.codeanalysis.domain;

import java.time.Instant;
import java.util.UUID;

public record CodeRepositoryView(
        UUID id,
        String name,
        String gitUrl,
        String branch,
        String credentialFingerprint,
        Instant createdAt,
        LatestAnalysisView latestAnalysis) {
}
