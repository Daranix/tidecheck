package io.tidecheck.feature.codeanalysis.domain;

import java.util.UUID;

public record CodeAnalysisFindingView(
        UUID id,
        String ruleId,
        String severity,
        String filePath,
        Integer startLine,
        Integer endLine,
        String message,
        String codeSnippet) {
}
