package io.tidecheck.feature.codeanalysis.domain.inventory;

import java.util.List;

public record SourceInventory(
        int fileCount,
        long lineCount,
        boolean truncated,
        List<LanguageStats> languages,
        List<FileStats> files) {

    public static SourceInventory empty() {
        return new SourceInventory(0, 0, false, List.of(), List.of());
    }
}
