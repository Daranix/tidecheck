package io.tidecheck.feature.dashboard.ports.out;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.dashboard.domain.CurrentFindings;
import io.tidecheck.feature.dashboard.domain.FinishedWindow;
import io.tidecheck.feature.scanning.domain.JobView;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Outbound port with the raw aggregates the dashboard needs. */
public interface DashboardQueryPort {

    Map<Finding.Severity, Long> openFindingsBySeverity();

    long activeImages();

    /** Raw finding row total; the same vulnerability can appear once per scan. */
    long openFindings();

    /** Latest completed scan per image plus every non-ignored finding row, for deduplication. */
    CurrentFindings currentFindings();

    long criticalOpenFindings();

    long scansLast24Hours();

    List<JobView> recentJobs(int limit);

    /** Finished jobs with {@code finishedAt} at or after the cutoff, plus their scanner outcomes. */
    FinishedWindow finishedSince(Instant since);
}
