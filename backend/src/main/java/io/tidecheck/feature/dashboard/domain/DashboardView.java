package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.scanning.domain.JobView;
import java.util.List;
import java.util.Map;

/** Dashboard read model. */
public record DashboardView(
        long activeImages,
        long openFindings,
        long criticalOpenFindings,
        long scansLast24Hours,
        Map<Finding.Severity, Long> findingsBySeverity,
        List<JobView> recentJobs,
        DashboardCharts charts) {
}
