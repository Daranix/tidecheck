package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.scanning.domain.JobView;
import java.util.List;
import java.util.Map;

/** Dashboard read model. */
public record DashboardView(
        long activeImages,
        /** Raw finding row total; a CVE can repeat across scans, so this is not a distinct count. */
        long openFindings,
        /** Distinct current findings: latest completed scan per image, deduplicated. */
        long currentFindings,
        long criticalOpenFindings,
        long scansLast24Hours,
        Map<Finding.Severity, Long> findingsBySeverity,
        List<JobView> recentJobs,
        DashboardCharts charts) {
}
