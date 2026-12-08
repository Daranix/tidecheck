package io.tidecheck.feature.codeanalysis.domain;

import io.tidecheck.feature.codeanalysis.domain.insights.AnalysisInventory;

/**
 * Everything the repository page shows about the analysed source: the newest run regardless of
 * status, the newest completed run that produced the inventory, and that inventory itself.
 */
public record CodeAnalysisSummaryView(
        CodeAnalysisJobView latestJob,
        CodeAnalysisJobView job,
        AnalysisInventory inventory) {
}
