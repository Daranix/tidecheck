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
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Driven adapter: the dashboard aggregates, executed by the database. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class PanacheDashboardRepository implements DashboardQueryPort {

    private final ScanJobService jobService;
    private final EntityMapper mapper;
    private final ObjectMapper json;

    @Override
    public Map<Finding.Severity, Long> openFindingsBySeverity() {
        List<Object[]> rows = Finding.getEntityManager()
                .createQuery(
                        "select f.severity, count(f) from Finding f where f.ignored = false group by f.severity",
                        Object[].class)
                .getResultList();
        return DashboardAggregates.severityCounts(rows);
    }

    @Override
    public long activeImages() {
        return Image.count("status", Image.Status.ACTIVE);
    }

    @Override
    public long openFindings() {
        return Finding.count("ignored", false);
    }

    @Override
    public long criticalOpenFindings() {
        return Finding.count("severity = ?1 and ignored = ?2",
                Finding.Severity.CRITICAL, false);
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

    @Override
    public List<ScannerOutcomes.Entry> recentScannerOutcomes(int limit) {
        List<ScannerOutcomes.Entry> entries = new ArrayList<>();
        for (ScanJob job : jobService.recent(limit)) {
            entries.addAll(ScannerOutcomes.from(job.scanners, job.status, parse(job.rawReport)));
        }
        return List.copyOf(entries);
    }

    private JsonNode parse(byte[] rawReport) {
        if (rawReport == null || rawReport.length == 0) {
            return null;
        }
        try {
            return json.readTree(rawReport);
        } catch (Exception exception) {
            // A malformed raw report must not break the dashboard; fall back to job status.
            return null;
        }
    }
}
