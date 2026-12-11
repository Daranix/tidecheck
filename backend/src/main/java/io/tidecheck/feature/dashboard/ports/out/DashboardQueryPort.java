package io.tidecheck.feature.dashboard.ports.out;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.dashboard.domain.CurrentFindings;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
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

    /** Per-scanner outcomes of the recent jobs, derived from each job's raw report. */
    List<ScannerOutcomes.Entry> recentScannerOutcomes(int limit);
}
