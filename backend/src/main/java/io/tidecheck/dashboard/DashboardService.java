package io.tidecheck.dashboard;

import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.ScanJobService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class DashboardService {

    private final ScanJobService jobService;
    private final EntityMapper mapper;

    public record DashboardView(
            long activeImages,
            long openFindings,
            long criticalOpenFindings,
            long scansLast24Hours,
            Map<Finding.Severity, Long> findingsBySeverity,
            List<ScanJobService.JobView> recentJobs) {
    }

    public DashboardView summary() {
        List<Object[]> rows = Finding.getEntityManager()
                .createQuery(
                        "select f.severity, count(f) from Finding f where f.status = :status group by f.severity",
                        Object[].class)
                .setParameter("status", Finding.Status.OPEN)
                .getResultList();
        Map<Finding.Severity, Long> bySeverity = aggregateSeverityCounts(rows);

        List<ScanJob> recentJobs = jobService.recent(5);
        Map<Long, String> imageReferences = jobService.imageReferencesFor(recentJobs);
        List<ScanJobService.JobView> recentViews = recentJobs.stream()
                .map(job -> mapper.toJobView(job, imageReferences.get(job.imageId)))
                .toList();

        return new DashboardView(
                Image.count("status", Image.Status.ACTIVE),
                Finding.count("status", Finding.Status.OPEN),
                Finding.count("severity = ?1 and status = ?2",
                        Finding.Severity.CRITICAL, Finding.Status.OPEN),
                ScanJob.count("createdAt > ?1", Instant.now().minus(24, ChronoUnit.HOURS)),
                bySeverity,
                recentViews);
    }

    static Map<Finding.Severity, Long> aggregateSeverityCounts(List<Object[]> rows) {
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
