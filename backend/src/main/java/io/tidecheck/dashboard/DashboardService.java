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
import java.util.stream.Collectors;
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
        Map<Finding.Severity, Long> bySeverity = Finding.<Finding>findAll().list().stream()
                .collect(Collectors.groupingBy(
                        finding -> finding.severity,
                        () -> new EnumMap<>(Finding.Severity.class),
                        Collectors.counting()));
        return new DashboardView(
                Image.count("status", Image.Status.ACTIVE),
                Finding.count("status", Finding.Status.OPEN),
                Finding.count("severity = ?1 and status = ?2",
                        Finding.Severity.CRITICAL, Finding.Status.OPEN),
                ScanJob.count("createdAt > ?1", Instant.now().minus(24, ChronoUnit.HOURS)),
                bySeverity,
                jobService.recent(5).stream().map(mapper::toJobView).toList());
    }
}
