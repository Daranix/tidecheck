package io.tidecheck.feature.reporting.adapters.out;

import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.domain.VulnerabilityDescription;
import io.tidecheck.feature.reporting.domain.ReportFinding;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.reporting.ports.out.ScanReportDataPort;
import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Driven adapter: reads the scan job, its image and its normalized findings through Panache. */
@ApplicationScoped
public class PanacheScanReportData implements ScanReportDataPort {

    @Override
    public Optional<ScanReportSource> load(UUID scanJobId) {
        ScanJob job = ScanJob.findById(scanJobId);
        if (job == null) {
            return Optional.empty();
        }
        Image image = Image.findById(job.imageId);
        List<Finding> entities = Finding.<Finding>find("scanJobId", Sort.by("id"), scanJobId).list();
        Map<String, Map<String, String>> descriptions = descriptions(entities);
        List<ReportFinding> findings = entities.stream()
                .map(finding -> toReportFinding(finding, descriptions))
                .toList();
        return Optional.of(new ScanReportSource(
                job.id,
                image == null ? "" : nullToEmpty(image.reference),
                image == null ? "" : nullToEmpty(image.digest),
                job.status == null ? "" : job.status.name(),
                job.scanners == null ? List.of() : List.of(job.scanners),
                job.triggeredBy,
                job.createdAt,
                job.startedAt,
                job.finishedAt,
                job.rawReport != null && job.rawReport.length > 0,
                findings));
    }

    private static Map<String, Map<String, String>> descriptions(List<Finding> findings) {
        List<String> vulnIds = findings.stream()
                .map(finding -> finding.vulnId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (vulnIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, String>> byVuln = new LinkedHashMap<>();
        for (VulnerabilityDescription description
                : VulnerabilityDescription.<VulnerabilityDescription>list("vulnId in ?1", vulnIds)) {
            byVuln.computeIfAbsent(description.vulnId, key -> new LinkedHashMap<>())
                    .put(description.scanner, description.description);
        }
        return byVuln;
    }

    private static ReportFinding toReportFinding(
            Finding finding, Map<String, Map<String, String>> descriptions) {
        String detail = descriptions
                .getOrDefault(finding.vulnId, Map.of())
                .get(finding.scanner);
        return new ReportFinding(
                finding.vulnId,
                Severity.from(finding.severity == null ? null : finding.severity.name()),
                finding.scanner,
                finding.component,
                finding.version,
                detail,
                finding.ignored,
                finding.note);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
