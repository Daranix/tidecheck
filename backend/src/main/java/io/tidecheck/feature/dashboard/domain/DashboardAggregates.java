package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.ArrayList;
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

    /**
     * Finished jobs (completed or failed, with a {@code finishedAt}) at or after the cutoff.
     * The boundary instant itself is inside the window.
     */
    public static List<JobView> finishedWithinWindow(List<JobView> jobs, Instant since) {
        if (jobs == null || since == null) {
            return List.of();
        }
        List<JobView> window = new ArrayList<>(jobs.size());
        for (JobView job : jobs) {
            if (job == null || job.finishedAt() == null || job.finishedAt().isBefore(since)) {
                continue;
            }
            if (job.status() == ScanJob.Status.COMPLETED || job.status() == ScanJob.Status.FAILED) {
                window.add(job);
            }
        }
        return List.copyOf(window);
    }

    /** Success rate over finished jobs: a partial or failed job counts as finished, not as success. */
    public static int successRate(List<JobView> finishedJobs) {
        if (finishedJobs == null || finishedJobs.isEmpty()) {
            return 0;
        }
        long succeeded = finishedJobs.stream()
                .filter(job -> job != null
                        && job.status() == ScanJob.Status.COMPLETED
                        && !job.partial())
                .count();
        return (int) Math.round((succeeded * 100.0) / finishedJobs.size());
    }

    private record CurrentFindingKey(UUID imageId, String vulnId, String component) {
    }
}
