package io.tidecheck.feature.dashboard.application;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.dashboard.domain.DashboardAggregates;
import io.tidecheck.feature.dashboard.domain.DashboardCharts;
import io.tidecheck.feature.dashboard.domain.DashboardView;
import io.tidecheck.feature.dashboard.domain.FinishedWindow;
import io.tidecheck.feature.dashboard.domain.ScanStatusBreakdown;
import io.tidecheck.feature.dashboard.domain.ScannerActivity;
import io.tidecheck.feature.dashboard.domain.SeverityBreakdown;
import io.tidecheck.feature.dashboard.domain.SeveritySlice;
import io.tidecheck.feature.dashboard.domain.StatusSlice;
import io.tidecheck.feature.dashboard.ports.out.DashboardQueryPort;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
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

    /** Chart-friendly ordering; matches the status donut legend. PARTIAL is derived. */
    private static final List<String> STATUS_KEYS = List.of(
            ScanJob.Status.COMPLETED.name(),
            "PARTIAL",
            ScanJob.Status.FAILED.name(),
            ScanJob.Status.RUNNING.name(),
            ScanJob.Status.QUEUED.name());

    private final DashboardQueryPort queries;

    public DashboardView summary() {
        Map<Finding.Severity, Long> bySeverity = queries.openFindingsBySeverity();
        List<JobView> recentViews = queries.recentJobs(5);
        Instant since = Instant.now().minus(24, ChronoUnit.HOURS);
        FinishedWindow window = queries.finishedSince(since);
        List<JobView> finishedInWindow = DashboardAggregates.finishedWithinWindow(window.jobs(), since);

        // The status slices stay a sample of the most recent jobs; the headline success
        // rate and the scanner activity use the complete finished window instead.
        ScanStatusBreakdown scanStatus = withSuccessRate(
                buildScanStatusBreakdown(recentViews),
                DashboardAggregates.successRate(finishedInWindow));
        DashboardCharts charts = new DashboardCharts(
                buildSeverityBreakdown(bySeverity),
                scanStatus,
                buildScannerActivity(window.scannerOutcomes()));

        return new DashboardView(
                queries.activeImages(),
                queries.openFindings(),
                DashboardAggregates.distinctCurrentFindings(queries.currentFindings()),
                queries.criticalOpenFindings(),
                queries.scansLast24Hours(),
                bySeverity,
                recentViews,
                charts);
    }

    static SeverityBreakdown buildSeverityBreakdown(Map<Finding.Severity, Long> bySeverity) {
        Map<Finding.Severity, Long> counts = bySeverity == null ? Map.of() : bySeverity;
        long total = 0L;
        for (Finding.Severity severity : SEVERITY_ORDER) {
            long count = counts.getOrDefault(severity, 0L);
            if (count > 0) {
                total += count;
            }
        }
        List<SeveritySlice> slices = new ArrayList<>();
        for (Finding.Severity severity : SEVERITY_ORDER) {
            long count = counts.getOrDefault(severity, 0L);
            if (count <= 0) {
                continue;
            }
            slices.add(SeveritySlice.of(severity, count, total));
        }
        return new SeverityBreakdown(total, List.copyOf(slices));
    }

    static ScanStatusBreakdown buildScanStatusBreakdown(List<JobView> jobs) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String key : STATUS_KEYS) {
            counts.put(key, 0L);
        }
        if (jobs != null) {
            for (JobView job : jobs) {
                if (job == null || job.status() == null) {
                    continue;
                }
                String key = job.status() == ScanJob.Status.COMPLETED && job.partial()
                        ? "PARTIAL"
                        : job.status().name();
                counts.merge(key, 1L, Long::sum);
            }
        }
        List<StatusSlice> slices = new ArrayList<>();
        long total = 0L;
        for (String key : STATUS_KEYS) {
            long count = counts.getOrDefault(key, 0L);
            if (count <= 0) {
                continue;
            }
            total += count;
            slices.add(new StatusSlice(key, count));
        }
        long succeeded = counts.getOrDefault(ScanJob.Status.COMPLETED.name(), 0L);
        long finished = succeeded
                + counts.getOrDefault("PARTIAL", 0L)
                + counts.getOrDefault(ScanJob.Status.FAILED.name(), 0L);
        int successRate = finished > 0 ? (int) Math.round((succeeded * 100.0) / finished) : 0;
        return new ScanStatusBreakdown(total, successRate, List.copyOf(slices));
    }

    /** Keeps the sampled status slices but reports the success rate of the full window. */
    static ScanStatusBreakdown withSuccessRate(ScanStatusBreakdown breakdown, int successRate) {
        return new ScanStatusBreakdown(breakdown.total(), successRate, breakdown.slices());
    }

    static List<ScannerActivity> buildScannerActivity(List<ScannerOutcomes.Entry> outcomes) {
        if (outcomes == null || outcomes.isEmpty()) {
            return List.of();
        }
        Map<String, Map<ScanJob.Status, Long>> byScanner = new LinkedHashMap<>();
        for (ScannerOutcomes.Entry entry : outcomes) {
            if (entry == null || entry.scanner() == null || entry.scanner().isBlank()) {
                continue;
            }
            Map<ScanJob.Status, Long> counts = byScanner.computeIfAbsent(entry.scanner(), key -> {
                Map<ScanJob.Status, Long> initial = new EnumMap<>(ScanJob.Status.class);
                for (ScanJob.Status status : ScanJob.Status.values()) {
                    initial.put(status, 0L);
                }
                return initial;
            });
            counts.merge(entry.status(), 1L, Long::sum);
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
