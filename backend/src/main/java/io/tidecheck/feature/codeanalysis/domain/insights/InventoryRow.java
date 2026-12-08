package io.tidecheck.feature.codeanalysis.domain.insights;

import java.util.Map;

public record InventoryRow(
        String path, String language, int lines, Map<String, Integer> findingCounts) {
}
