package io.tidecheck.feature.triage.adapters.out;

import io.tidecheck.feature.scanning.domain.ScanFindingPage;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.scanning.application.FindingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** Driven adapter: maps the existing Panache-backed finding service to the triage port. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class PanacheFindingRepository implements FindingRepositoryPort {

    private final FindingService findingService;
    private final EntityMapper mapper;

    @Override
    public List<FindingView> search(
            Finding.Severity severity,
            Finding.Status status,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir) {
        return findingService.search(severity, status, imageId, scanJobId, query, sortBy, sortDir).stream()
                .map(mapper::toFindingView)
                .toList();
    }

    @Override
    public FindingPage searchPage(
            Finding.Severity severity,
            Finding.Status status,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size) {
        ScanFindingPage result = findingService.searchPage(
                severity, status, imageId, scanJobId, query, sortBy, sortDir, page, size);
        return new FindingPage(
                result.items().stream().map(mapper::toFindingView).toList(),
                result.totalItems());
    }

    @Override
    public boolean updateStatus(UUID findingId, Finding.Status status) {
        return findingService.updateStatus(findingId, status);
    }
}
