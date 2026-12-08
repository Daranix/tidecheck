package io.tidecheck.feature.codeanalysis.domain.insights;

import java.util.List;

public record AnalysisInventory(
        int fileCount,
        long lineCount,
        boolean truncated,
        List<LanguageRow> languages,
        List<InventoryRow> files) {

    public static AnalysisInventory empty() {
        return new AnalysisInventory(0, 0, false, List.of(), List.of());
    }
}
