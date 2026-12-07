package io.tidecheck.feature.dashboard.adapters.out;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.dashboard.domain.DashboardAggregates;
import io.tidecheck.feature.dashboard.ports.out.DashboardQueryPort;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scanning.domain.JobView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Driven adapter: the dashboard aggregates, executed by the database. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class PanacheDashboardRepository implements DashboardQueryPort {

    private final ScanJobService jobService;
    private final EntityMapper mapper;

    @Override
    public Map<Finding.Severity, Long> openFindingsBySeverity() {
        List<Object[]> rows = Finding.getEntityManager()
                .createQuery(
                        "select f.severity, count(f) from Finding f where f.status = :status group by f.severity",
                        Object[].class)
                .setParameter("status", Finding.Status.OPEN)
                .getResultList();
        return DashboardAggregates.severityCounts(rows);
    }

    @Override
    public long activeImages() {
        return Image.count("status", Image.Status.ACTIVE);
    }

    @Override
    public long openFindings() {
        return Finding.count("status", Finding.Status.OPEN);
    }

    @Override
    public long criticalOpenFindings() {
        return Finding.count("severity = ?1 and status = ?2",
                Finding.Severity.CRITICAL, Finding.Status.OPEN);
    }

    @Override
    public long scansLast24Hours() {
        return ScanJob.count("createdAt > ?1", Instant.now().minus(24, ChronoUnit.HOURS));
    }

    @Override
    public List<JobView> recentJobs(int limit) {
        List<ScanJob> recent = jobService.recent(limit);
        Map<UUID, String> imageReferences = jobService.imageReferencesFor(recent);
        return recent.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();
    }
}
