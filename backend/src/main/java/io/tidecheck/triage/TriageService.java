package io.tidecheck.triage;

import io.tidecheck.domain.Finding;
import io.tidecheck.scan.FindingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.List;

@ApplicationScoped
public class TriageService {

    private final FindingService findingService;

    @Inject
    public TriageService(FindingService findingService) {
        this.findingService = findingService;
    }

    public record FindingView(
            Long id,
            Long scanJobId,
            String scanner,
            String vulnId,
            Finding.Severity severity,
            String component,
            String version,
            String detail,
            Finding.Status status,
            Instant createdAt) {

        public static FindingView from(Finding finding) {
            return new FindingView(
                    finding.id,
                    finding.scanJobId,
                    finding.scanner,
                    finding.vulnId,
                    finding.severity,
                    finding.component,
                    finding.version,
                    finding.detail,
                    finding.status,
                    finding.createdAt);
        }
    }

    public List<FindingView> search(
            Finding.Severity severity, Finding.Status status, Long imageId) {
        return findingService.search(severity, status, imageId).stream()
                .map(FindingView::from)
                .toList();
    }

    public boolean setStatus(Long findingId, Finding.Status status) {
        return findingService.updateStatus(findingId, status);
    }
}
