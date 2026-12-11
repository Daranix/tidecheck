package io.tidecheck.feature.triage.application;

import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/** Application service: orchestration only, all persistence goes through the port. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class TriageApplicationService implements TriageUseCase {

    private final FindingRepositoryPort findings;

    @Override
    public List<FindingView> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir) {
        return findings.search(severity, ignored, imageId, scanJobId, query, sortBy, sortDir);
    }

    @Override
    public FindingPage searchPage(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size) {
        return findings.searchPage(
                severity, ignored, imageId, scanJobId, query, sortBy, sortDir, page, size);
    }

    @Override
    public FindingAggregate summarize(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query) {
        return findings.summarize(severity, ignored, imageId, scanJobId, query);
    }

    @Override
    public Optional<FindingDetail> findDetail(UUID findingId) {
        return findings.findDetail(findingId);
    }

    @Override
    public boolean updateTriage(UUID findingId, Boolean ignored, String note) {
        return findings.updateTriage(findingId, ignored, note);
    }
}
