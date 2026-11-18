package io.tidecheck.triage;

import io.tidecheck.domain.Finding;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.FindingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class TriageService {

    private final FindingService findingService;
    private final EntityMapper mapper;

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
    }

    public List<FindingView> search(
            Finding.Severity severity, Finding.Status status, Long imageId) {
        return findingService.search(severity, status, imageId).stream()
                .map(mapper::toFindingView)
                .toList();
    }

    public boolean setStatus(Long findingId, Finding.Status status) {
        return findingService.updateStatus(findingId, status);
    }
}
