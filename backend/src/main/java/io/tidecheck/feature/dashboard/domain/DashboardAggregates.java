package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Pure aggregation helpers shared by the dashboard adapter and its tests. */
public final class DashboardAggregates {

    private DashboardAggregates() {
    }

    public static Map<Finding.Severity, Long> severityCounts(List<Object[]> rows) {
        Map<Finding.Severity, Long> bySeverity = new EnumMap<>(Finding.Severity.class);
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] instanceof Finding.Severity severity
                    && row[1] instanceof Number count) {
                bySeverity.put(severity, count.longValue());
            }
        }
        return bySeverity;
    }
}
