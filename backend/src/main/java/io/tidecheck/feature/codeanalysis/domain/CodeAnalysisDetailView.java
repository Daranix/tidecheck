package io.tidecheck.feature.codeanalysis.domain;

import java.util.List;

public record CodeAnalysisDetailView(
        CodeAnalysisJobView job,
        List<CodeAnalysisFindingView> findings) {
}
