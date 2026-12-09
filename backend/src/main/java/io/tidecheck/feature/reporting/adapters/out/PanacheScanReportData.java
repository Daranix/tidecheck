package io.tidecheck.feature.reporting.adapters.out;

import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.reporting.domain.ReportFinding;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.reporting.ports.out.ScanReportDataPort;
import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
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
        List<ReportFinding> findings = Finding.<Finding>find("scanJobId", Sort.by("id"), scanJobId)
                .stream()
                .map(PanacheScanReportData::toReportFinding)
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

    private static ReportFinding toReportFinding(Finding finding) {
        return new ReportFinding(
                finding.vulnId,
                Severity.from(finding.severity == null ? null : finding.severity.name()),
                finding.scanner,
                finding.component,
                finding.version,
                finding.detail,
                finding.status == null ? null : finding.status.name());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
