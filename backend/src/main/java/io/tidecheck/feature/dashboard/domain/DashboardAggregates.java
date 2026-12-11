package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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

    /**
     * Distinct current findings: per image, only the latest completed scan counts, and rows are
     * deduplicated by image + vulnId + component. Findings from superseded scans are ignored.
     */
    public static long distinctCurrentFindings(CurrentFindings data) {
        if (data == null || data.latestCompletedJobByImage() == null || data.findings() == null) {
            return 0L;
        }
        Set<CurrentFindingKey> distinct = new HashSet<>();
        for (CurrentFinding finding : data.findings()) {
            if (finding == null || finding.imageId() == null || finding.scanJobId() == null) {
                continue;
            }
            UUID latestScan = data.latestCompletedJobByImage().get(finding.imageId());
            if (latestScan == null || !latestScan.equals(finding.scanJobId())) {
                continue;
            }
            distinct.add(new CurrentFindingKey(
                    finding.imageId(), finding.vulnId(), finding.component()));
        }
        return distinct.size();
    }

    private record CurrentFindingKey(UUID imageId, String vulnId, String component) {
    }
}
