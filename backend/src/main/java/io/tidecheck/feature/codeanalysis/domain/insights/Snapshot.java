package io.tidecheck.feature.codeanalysis.domain.insights;

import io.tidecheck.domain.CodeAnalysisJob;

/** An analysis run with its finding tally; {@code inventory} is only loaded for the summary. */
public record Snapshot(CodeAnalysisJob job, FindingsTally tally, AnalysisInventory inventory) {
}
