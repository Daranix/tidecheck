package io.tidecheck.feature.dashboard.application;

import java.util.UUID;
import io.tidecheck.feature.dashboard.domain.CurrentFinding;
import io.tidecheck.feature.dashboard.domain.CurrentFindings;
import io.tidecheck.feature.dashboard.domain.DashboardAggregates;
import io.tidecheck.feature.dashboard.domain.DashboardView;
import io.tidecheck.feature.dashboard.domain.FinishedWindow;
import io.tidecheck.feature.dashboard.domain.ScanStatusBreakdown;
import io.tidecheck.feature.dashboard.domain.ScannerActivity;
import io.tidecheck.feature.dashboard.domain.SeverityBreakdown;
import io.tidecheck.feature.dashboard.ports.out.DashboardQueryPort;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DashboardServiceTest {

    private static JobView job(UUID id, ScanJob.Status status, String... scanners) {
        Instant now = Instant.parse("2026-11-18T10:00:00Z");
        return new JobView(id, UUID.randomUUID(), "registry.example.com/app:1.0", null, status,
                false, List.of(scanners), "user", null, now, now, now);
    }

    private static JobView finishedJob(Instant finishedAt, ScanJob.Status status, boolean partial) {
        return new JobView(UUID.randomUUID(), UUID.randomUUID(), "registry.example.com/app:1.0", null,
                status, partial, List.of("trivy"), "user", null,
                finishedAt.minusSeconds(60), finishedAt.minusSeconds(30), finishedAt);
    }

    private static JobView runningJob(Instant startedAt) {
        return new JobView(UUID.randomUUID(), UUID.randomUUID(), "registry.example.com/app:1.0", null,
                ScanJob.Status.RUNNING, false, List.of("trivy"), "user", null,
                startedAt, startedAt, null);
    }

    @Test
    void aggregatesSeverityCountsSafely() {
        List<Object[]> rows = List.of(
                new Object[] {Finding.Severity.CRITICAL, 3L},
                new Object[] {Finding.Severity.HIGH, 11},
                new Object[] {null, 99L});

        Map<Finding.Severity, Long> aggregated = DashboardAggregates.severityCounts(rows);

        assertEquals(2, aggregated.size());
        assertEquals(3L, aggregated.get(Finding.Severity.CRITICAL));
        assertEquals(11L, aggregated.get(Finding.Severity.HIGH));
    }

    @Test
    void emptyRowsProduceEmptyMap() {
        assertTrue(DashboardAggregates.severityCounts(List.of()).isEmpty());
    }

    @Test
    void severityBreakdownComputesTotalOrderAndRelativePercent() {
        Map<Finding.Severity, Long> counts = Map.of(
                Finding.Severity.HIGH, 11L,
                Finding.Severity.CRITICAL, 3L,
                Finding.Severity.LOW, 0L);

        SeverityBreakdown breakdown = DashboardService.buildSeverityBreakdown(counts);

        assertEquals(14L, breakdown.total());
        assertEquals(2, breakdown.slices().size());
        assertEquals(Finding.Severity.CRITICAL, breakdown.slices().get(0).severity());
        assertEquals(21, breakdown.slices().get(0).percent());
        assertEquals(Finding.Severity.HIGH, breakdown.slices().get(1).severity());
        assertEquals(79, breakdown.slices().get(1).percent());
    }

    @Test
    void severityBreakdownPercentIsRelativeToTotalNotToMaxSlice() {
        Map<Finding.Severity, Long> counts = Map.of(
                Finding.Severity.CRITICAL, 2L,
                Finding.Severity.HIGH, 21L,
                Finding.Severity.MEDIUM, 62L,
                Finding.Severity.LOW, 12L,
                Finding.Severity.UNKNOWN, 3L);

        SeverityBreakdown breakdown = DashboardService.buildSeverityBreakdown(counts);

        assertEquals(100L, breakdown.total());
        assertEquals(5, breakdown.slices().size());
        assertEquals(2, breakdown.slices().get(0).percent());
        assertEquals(21, breakdown.slices().get(1).percent());
        // The max slice is MEDIUM; a max-relative calculation would report 100 here.
        assertEquals(62, breakdown.slices().get(2).percent());
        assertEquals(12, breakdown.slices().get(3).percent());
        assertEquals(3, breakdown.slices().get(4).percent());
        int sum = breakdown.slices().stream().mapToInt(slice -> slice.percent()).sum();
        assertEquals(100, sum);
    }

    @Test
    void severityBreakdownOfEmptyCountsIsEmpty() {
        SeverityBreakdown breakdown = DashboardService.buildSeverityBreakdown(Map.of());

        assertEquals(0L, breakdown.total());
        assertTrue(breakdown.slices().isEmpty());
    }

    @Test
    void scanStatusBreakdownCountsStatusesAndSuccessRate() {
        List<JobView> jobs = List.of(
                job(UUID.randomUUID(), ScanJob.Status.COMPLETED, "trivy"),
                job(UUID.randomUUID(), ScanJob.Status.COMPLETED, "trivy"),
                job(UUID.randomUUID(), ScanJob.Status.COMPLETED, "trivy"),
                job(UUID.randomUUID(), ScanJob.Status.FAILED, "trivy"),
                job(UUID.randomUUID(), ScanJob.Status.RUNNING, "trivy"));

        ScanStatusBreakdown breakdown = DashboardService.buildScanStatusBreakdown(jobs);

        assertEquals(5L, breakdown.total());
        assertEquals(75, breakdown.successRate());
        assertEquals(3, breakdown.slices().size());
        assertEquals("COMPLETED", breakdown.slices().get(0).status());
        assertEquals(3L, breakdown.slices().get(0).count());
        assertEquals("FAILED", breakdown.slices().get(1).status());
        assertEquals("RUNNING", breakdown.slices().get(2).status());
    }

    @Test
    void scanStatusBreakdownSeparatesPartialJobs() {
        JobView partial = new JobView(
                UUID.randomUUID(), UUID.randomUUID(), "registry.example.com/app:1.0", null,
                ScanJob.Status.COMPLETED, true, List.of("trivy"), "user", "grype: boom",
                Instant.parse("2026-11-18T10:00:00Z"),
                Instant.parse("2026-11-18T10:00:00Z"),
                Instant.parse("2026-11-18T10:00:00Z"));
        List<JobView> jobs = List.of(
                job(UUID.randomUUID(), ScanJob.Status.COMPLETED, "trivy"),
                partial,
                job(UUID.randomUUID(), ScanJob.Status.FAILED, "trivy"));

        ScanStatusBreakdown breakdown = DashboardService.buildScanStatusBreakdown(jobs);

        assertEquals(3L, breakdown.total());
        assertEquals(3, breakdown.slices().size());
        assertEquals("COMPLETED", breakdown.slices().get(0).status());
        assertEquals(1L, breakdown.slices().get(0).count());
        assertEquals("PARTIAL", breakdown.slices().get(1).status());
        assertEquals(1L, breakdown.slices().get(1).count());
        assertEquals("FAILED", breakdown.slices().get(2).status());
        // A partial job counts as finished but not as a success.
        assertEquals(33, breakdown.successRate());
    }

    @Test
    void scanStatusBreakdownWithoutFinishedJobsReportsZeroRate() {
        ScanStatusBreakdown breakdown = DashboardService.buildScanStatusBreakdown(
                List.of(job(UUID.randomUUID(), ScanJob.Status.QUEUED, "trivy")));

        assertEquals(0, breakdown.successRate());
        assertEquals(1L, breakdown.total());
        assertEquals("QUEUED", breakdown.slices().get(0).status());
    }

    private static ScannerOutcomes.Entry run(String scanner, ScanJob.Status status) {
        return new ScannerOutcomes.Entry(scanner, status);
    }

    @Test
    void scannerActivityGroupsByScannerAndSortsByTotal() {
        List<ScannerOutcomes.Entry> outcomes = List.of(
                run("trivy", ScanJob.Status.COMPLETED),
                run("grype", ScanJob.Status.COMPLETED),
                run("grype", ScanJob.Status.FAILED),
                run("grype", ScanJob.Status.COMPLETED));

        List<ScannerActivity> activity = DashboardService.buildScannerActivity(outcomes);

        assertEquals(2, activity.size());
        assertEquals("grype", activity.get(0).scanner());
        assertEquals(3L, activity.get(0).total());
        assertEquals(2L, activity.get(0).counts().get(ScanJob.Status.COMPLETED));
        assertEquals(1L, activity.get(0).counts().get(ScanJob.Status.FAILED));
        assertEquals("trivy", activity.get(1).scanner());
        assertEquals(1L, activity.get(1).total());
    }

    @Test
    void scannerActivityReportsFailedScannerEvenWhenTheJobCompleted() {
        // The job completed because grype succeeded, but trivy exited non-zero.
        List<ScannerOutcomes.Entry> outcomes = List.of(
                run("trivy", ScanJob.Status.FAILED),
                run("grype", ScanJob.Status.COMPLETED));

        List<ScannerActivity> activity = DashboardService.buildScannerActivity(outcomes);

        ScannerActivity trivy = activity.stream()
                .filter(item -> item.scanner().equals("trivy"))
                .findFirst()
                .orElseThrow();
        assertEquals(1L, trivy.counts().get(ScanJob.Status.FAILED));
        assertEquals(0L, trivy.counts().get(ScanJob.Status.COMPLETED));
    }

    @Test
    void scannerActivityOfNoJobsIsEmpty() {
        assertTrue(DashboardService.buildScannerActivity(List.of()).isEmpty());
    }

    @Test
    void finishedWithinWindowIncludesTheCutoffInstantAndExcludesEarlierJobs() {
        Instant cutoff = Instant.parse("2026-11-18T10:00:00Z");
        JobView atCutoff = finishedJob(cutoff, ScanJob.Status.COMPLETED, false);
        JobView before = finishedJob(cutoff.minusMillis(1), ScanJob.Status.COMPLETED, false);
        JobView after = finishedJob(cutoff.plusSeconds(60), ScanJob.Status.COMPLETED, false);
        JobView running = runningJob(cutoff.plusSeconds(60));

        List<JobView> window = DashboardAggregates.finishedWithinWindow(
                List.of(atCutoff, before, after, running), cutoff);

        assertEquals(List.of(atCutoff, after), window);
    }

    @Test
    void successRateCountsOnlyFinishedJobsInsideTheLast24Hours() {
        Instant now = Instant.now();
        JobView insideCompleted = finishedJob(now.minus(1, ChronoUnit.HOURS), ScanJob.Status.COMPLETED, false);
        JobView insideFailed = finishedJob(now.minus(23, ChronoUnit.HOURS), ScanJob.Status.FAILED, false);
        JobView outsideCompleted = finishedJob(now.minus(25, ChronoUnit.HOURS), ScanJob.Status.COMPLETED, false);
        JobView runningInside = runningJob(now.minus(1, ChronoUnit.HOURS));
        AtomicReference<Instant> requestedSince = new AtomicReference<>();

        DashboardView view = new DashboardService(windowPort(
                List.of(insideCompleted, insideFailed, outsideCompleted, runningInside),
                List.of(), requestedSince)).summary();

        // 1 success out of the 2 finished jobs inside the window; the 25h-old success must not count.
        assertEquals(50, view.charts().scanStatus().successRate());
        long requestedAgeMinutes = Duration.between(requestedSince.get(), Instant.now()).toMinutes();
        assertEquals(24 * 60, requestedAgeMinutes, 1);
    }

    @Test
    void scannerActivityUsesTheFinishedWindowOutcomes() {
        AtomicReference<Instant> requestedSince = new AtomicReference<>();
        List<ScannerOutcomes.Entry> windowOutcomes = List.of(
                run("trivy", ScanJob.Status.COMPLETED),
                run("grype", ScanJob.Status.FAILED));

        DashboardView view = new DashboardService(windowPort(
                List.of(), windowOutcomes, requestedSince)).summary();

        assertEquals(2, view.charts().scannerActivity().size());
        assertEquals("grype", view.charts().scannerActivity().get(0).scanner());
        assertEquals(1L, view.charts().scannerActivity().get(1).total());
    }

    private static DashboardQueryPort port(long rawOpenFindings, CurrentFindings currentFindings) {
        return new DashboardQueryPort() {
            @Override
            public Map<Finding.Severity, Long> openFindingsBySeverity() {
                return Map.of();
            }

            @Override
            public long activeImages() {
                return 0;
            }

            @Override
            public long openFindings() {
                return rawOpenFindings;
            }

            @Override
            public long criticalOpenFindings() {
                return 0;
            }

            @Override
            public long scansLast24Hours() {
                return 0;
            }

            @Override
            public List<JobView> recentJobs(int limit) {
                return List.of();
            }

            @Override
            public FinishedWindow finishedSince(Instant since) {
                return new FinishedWindow(List.of(), List.of());
            }

            @Override
            public CurrentFindings currentFindings() {
                return currentFindings;
            }
        };
    }

    private static DashboardQueryPort windowPort(
            List<JobView> finished,
            List<ScannerOutcomes.Entry> outcomes,
            AtomicReference<Instant> requestedSince) {
        return new DashboardQueryPort() {
            @Override
            public Map<Finding.Severity, Long> openFindingsBySeverity() {
                return Map.of();
            }

            @Override
            public long activeImages() {
                return 0;
            }

            @Override
            public long openFindings() {
                return 0;
            }

            @Override
            public long criticalOpenFindings() {
                return 0;
            }

            @Override
            public long scansLast24Hours() {
                return 0;
            }

            @Override
            public List<JobView> recentJobs(int limit) {
                return List.of();
            }

            @Override
            public FinishedWindow finishedSince(Instant since) {
                requestedSince.set(since);
                return new FinishedWindow(finished, outcomes);
            }

            @Override
            public CurrentFindings currentFindings() {
                return new CurrentFindings(Map.of(), List.of());
            }
        };
    }

    @Test
    void summaryExposesRawRowTotalAndDistinctCurrentFindings() {
        UUID image = UUID.randomUUID();
        UUID supersededScan = UUID.randomUUID();
        UUID latestScan = UUID.randomUUID();
        CurrentFindings current = new CurrentFindings(
                Map.of(image, latestScan),
                List.of(
                        new CurrentFinding(image, supersededScan, "CVE-2026-1234", "openssl"),
                        new CurrentFinding(image, latestScan, "CVE-2026-1234", "openssl")));

        DashboardView view = new DashboardService(port(2, current)).summary();

        // The same CVE appears in two scan rows: the raw total counts both.
        assertEquals(2, view.openFindings());
        // ...but only one distinct vulnerability is current for that image.
        assertEquals(1, view.currentFindings());
    }

    @Test
    void currentFindingsIgnoresFindingsFromSupersededScans() {
        UUID image = UUID.randomUUID();
        UUID supersededScan = UUID.randomUUID();
        UUID latestScan = UUID.randomUUID();
        CurrentFindings current = new CurrentFindings(
                Map.of(image, latestScan),
                List.of(
                        new CurrentFinding(image, supersededScan, "CVE-2026-0001", "liba"),
                        new CurrentFinding(image, latestScan, "CVE-2026-0002", "libb")));

        long distinct = DashboardAggregates.distinctCurrentFindings(current);

        assertEquals(1, distinct);
    }

    @Test
    void currentFindingsCountsTheSameCveOnDifferentImagesSeparately() {
        UUID firstImage = UUID.randomUUID();
        UUID secondImage = UUID.randomUUID();
        UUID firstScan = UUID.randomUUID();
        UUID secondScan = UUID.randomUUID();
        CurrentFindings current = new CurrentFindings(
                Map.of(firstImage, firstScan, secondImage, secondScan),
                List.of(
                        new CurrentFinding(firstImage, firstScan, "CVE-2026-1234", "openssl"),
                        new CurrentFinding(secondImage, secondScan, "CVE-2026-1234", "openssl")));

        long distinct = DashboardAggregates.distinctCurrentFindings(current);

        assertEquals(2, distinct);
    }

    @Test
    void currentFindingsKeepsDifferentComponentsOfTheSameCve() {
        UUID image = UUID.randomUUID();
        UUID scan = UUID.randomUUID();
        CurrentFindings current = new CurrentFindings(
                Map.of(image, scan),
                List.of(
                        new CurrentFinding(image, scan, "CVE-2026-1234", "openssl"),
                        new CurrentFinding(image, scan, "CVE-2026-1234", "libcurl")));

        long distinct = DashboardAggregates.distinctCurrentFindings(current);

        assertEquals(2, distinct);
    }

    @Test
    void currentFindingsWithoutDataIsZero() {
        assertEquals(0, DashboardAggregates.distinctCurrentFindings(new CurrentFindings(Map.of(), List.of())));
        assertEquals(0, DashboardAggregates.distinctCurrentFindings(null));
    }
}
