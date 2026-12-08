package io.tidecheck.feature.codeanalysis.domain.insights;

import java.util.Map;

public record FindingsTally(int total, Map<String, Integer> bySeverity) {

    public static FindingsTally empty() {
        return new FindingsTally(0, Map.of());
    }
}
