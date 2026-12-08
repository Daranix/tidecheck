package io.tidecheck.feature.codeanalysis.domain;

import java.util.List;

/** A whole flagged file plus the run's findings for it, so the UI can mark the lines. */
public record CodeAnalysisFileView(
        String path,
        String language,
        int lineCount,
        String content,
        boolean truncated,
        List<CodeAnalysisFindingView> findings) {
}
