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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class DashboardService {

    /** Chart-friendly ordering; the frontend renders slices in this sequence. */
    private static final List<Finding.Severity> SEVERITY_ORDER = List.of(Finding.Severity.values());

    /** Chart-friendly ordering; matches the status donut legend. */
    private static final List<ScanJob.Status> STATUS_ORDER = List.of(
            ScanJob.Status.COMPLETED,
            ScanJob.Status.FAILED,
            ScanJob.Status.RUNNING,
            ScanJob.Status.QUEUED);

    private final ScanJobService jobService;
    private final EntityMapper mapper;

    public record DashboardView(
            long activeImages,
            long openFindings,
            long criticalOpenFindings,
            long scansLast24Hours,
            Map<Finding.Severity, Long> findingsBySeverity,
            List<ScanJobService.JobView> recentJobs,
            DashboardCharts charts) {
    }

    /** Precomputed series so the SPA renders charts without aggregating raw data. */
    public record DashboardCharts(
            SeverityBreakdown severity,
            ScanStatusBreakdown scanStatus,
            List<ScannerActivity> scannerActivity) {
    }

    public record SeverityBreakdown(long total, List<SeveritySlice> slices) {
    }

    public record SeveritySlice(Finding.Severity severity, long count, int percent) {
    }

    public record ScanStatusBreakdown(long total, int successRate, List<StatusSlice> slices) {
    }

    public record StatusSlice(ScanJob.Status status, long count) {
    }

    public record ScannerActivity(String scanner, long total, Map<ScanJob.Status, Long> counts) {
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

        DashboardCharts charts = new DashboardCharts(
                buildSeverityBreakdown(bySeverity),
                buildScanStatusBreakdown(recentViews),
                buildScannerActivity(recentViews));

        return new DashboardView(
                Image.count("status", Image.Status.ACTIVE),
                Finding.count("status", Finding.Status.OPEN),
                Finding.count("severity = ?1 and status = ?2",
                        Finding.Severity.CRITICAL, Finding.Status.OPEN),
                ScanJob.count("createdAt > ?1", Instant.now().minus(24, ChronoUnit.HOURS)),
                bySeverity,
                recentViews,
                charts);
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

    static SeverityBreakdown buildSeverityBreakdown(Map<Finding.Severity, Long> bySeverity) {
        Map<Finding.Severity, Long> counts = bySeverity == null ? Map.of() : bySeverity;
        long max = 1L;
        for (long count : counts.values()) {
            if (count > max) {
                max = count;
            }
        }
        List<SeveritySlice> slices = new ArrayList<>();
        long total = 0L;
        for (Finding.Severity severity : SEVERITY_ORDER) {
            long count = counts.getOrDefault(severity, 0L);
            if (count <= 0) {
                continue;
            }
            total += count;
            int percent = (int) Math.round((count * 100.0) / max);
            slices.add(new SeveritySlice(severity, count, percent));
        }
        return new SeverityBreakdown(total, List.copyOf(slices));
    }

    static ScanStatusBreakdown buildScanStatusBreakdown(List<ScanJobService.JobView> jobs) {
        Map<ScanJob.Status, Long> counts = new EnumMap<>(ScanJob.Status.class);
        for (ScanJob.Status status : ScanJob.Status.values()) {
            counts.put(status, 0L);
        }
        if (jobs != null) {
            for (ScanJobService.JobView job : jobs) {
                if (job != null && job.status() != null) {
                    counts.merge(job.status(), 1L, Long::sum);
                }
            }
        }
        List<StatusSlice> slices = new ArrayList<>();
        long total = 0L;
        for (ScanJob.Status status : STATUS_ORDER) {
            long count = counts.getOrDefault(status, 0L);
            if (count <= 0) {
                continue;
            }
            total += count;
            slices.add(new StatusSlice(status, count));
        }
        long completed = counts.getOrDefault(ScanJob.Status.COMPLETED, 0L);
        long failed = counts.getOrDefault(ScanJob.Status.FAILED, 0L);
        long finished = completed + failed;
        int successRate = finished > 0 ? (int) Math.round((completed * 100.0) / finished) : 0;
        return new ScanStatusBreakdown(total, successRate, List.copyOf(slices));
    }

    static List<ScannerActivity> buildScannerActivity(List<ScanJobService.JobView> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return List.of();
        }
        Map<String, Map<ScanJob.Status, Long>> byScanner = new LinkedHashMap<>();
        for (ScanJobService.JobView job : jobs) {
            if (job == null || job.scanners() == null || job.status() == null) {
                continue;
            }
            for (String scanner : job.scanners()) {
                if (scanner == null || scanner.isBlank()) {
                    continue;
                }
                Map<ScanJob.Status, Long> counts = byScanner.computeIfAbsent(scanner, key -> {
                    Map<ScanJob.Status, Long> initial = new EnumMap<>(ScanJob.Status.class);
                    for (ScanJob.Status status : ScanJob.Status.values()) {
                        initial.put(status, 0L);
                    }
                    return initial;
                });
                counts.merge(job.status(), 1L, Long::sum);
            }
        }
        List<ScannerActivity> activity = new ArrayList<>(byScanner.size());
        for (Map.Entry<String, Map<ScanJob.Status, Long>> entry : byScanner.entrySet()) {
            long total = entry.getValue().values().stream().mapToLong(Long::longValue).sum();
            activity.add(new ScannerActivity(entry.getKey(), total, Map.copyOf(entry.getValue())));
        }
        activity.sort((a, b) -> {
            int byTotal = Long.compare(b.total(), a.total());
            return byTotal != 0 ? byTotal : a.scanner().compareTo(b.scanner());
        });
        return List.copyOf(activity);
    }
}
