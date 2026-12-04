package io.tidecheck.feature.dashboard.ports.out;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.scanning.domain.JobView;
import java.util.List;
import java.util.Map;

/** Outbound port with the raw aggregates the dashboard needs. */
public interface DashboardQueryPort {

    Map<Finding.Severity, Long> openFindingsBySeverity();

    long activeImages();

    long openFindings();

    long criticalOpenFindings();

    long scansLast24Hours();

    List<JobView> recentJobs(int limit);
}
