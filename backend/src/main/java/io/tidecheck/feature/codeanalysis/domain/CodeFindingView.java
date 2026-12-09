package io.tidecheck.feature.codeanalysis.domain;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.UUID;

public record CodeFindingView(
        String source,
        UUID id,
        UUID codeRepositoryId,
        String codeRepositoryName,
        UUID analysisJobId,
        String ruleId,
        Finding.Severity severity,
        String filePath,
        Integer startLine,
        Integer endLine,
        String message,
        String codeSnippet,
        boolean ignored,
        String note,
        Instant createdAt) {
}
