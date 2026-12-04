package io.tidecheck.feature.dashboard.application;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.dashboard.domain.DashboardCharts;
import io.tidecheck.feature.dashboard.domain.DashboardView;
import io.tidecheck.feature.dashboard.domain.ScanStatusBreakdown;
import io.tidecheck.feature.dashboard.domain.ScannerActivity;
import io.tidecheck.feature.dashboard.domain.SeverityBreakdown;
import io.tidecheck.feature.dashboard.domain.SeveritySlice;
import io.tidecheck.feature.dashboard.domain.StatusSlice;
import io.tidecheck.feature.dashboard.ports.out.DashboardQueryPort;
import io.tidecheck.feature.scanning.domain.JobView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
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

    private final DashboardQueryPort queries;

    public DashboardView summary() {
        Map<Finding.Severity, Long> bySeverity = queries.openFindingsBySeverity();
        List<JobView> recentViews = queries.recentJobs(5);
        DashboardCharts charts = new DashboardCharts(
                buildSeverityBreakdown(bySeverity),
                buildScanStatusBreakdown(recentViews),
                buildScannerActivity(recentViews));

        return new DashboardView(
                queries.activeImages(),
                queries.openFindings(),
                queries.criticalOpenFindings(),
                queries.scansLast24Hours(),
                bySeverity,
                recentViews,
                charts);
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

    static ScanStatusBreakdown buildScanStatusBreakdown(List<JobView> jobs) {
        Map<ScanJob.Status, Long> counts = new EnumMap<>(ScanJob.Status.class);
        for (ScanJob.Status status : ScanJob.Status.values()) {
            counts.put(status, 0L);
        }
        if (jobs != null) {
            for (JobView job : jobs) {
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

    static List<ScannerActivity> buildScannerActivity(List<JobView> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return List.of();
        }
        Map<String, Map<ScanJob.Status, Long>> byScanner = new LinkedHashMap<>();
        for (JobView job : jobs) {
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
