package io.tidecheck.feature.triage.application;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** Application service: orchestration only, all persistence goes through the port. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class TriageApplicationService implements TriageUseCase {

    private final FindingRepositoryPort findings;

    @Override
    public List<FindingView> search(
            Finding.Severity severity,
            Finding.Status status,
            Long imageId,
            Long scanJobId,
            String query,
            String sortBy,
            String sortDir) {
        return findings.search(severity, status, imageId, scanJobId, query, sortBy, sortDir);
    }

    @Override

    public FindingPage searchPage(

            Finding.Severity severity,

            Finding.Status status,

            Long imageId,

            Long scanJobId,

            String query,

            String sortBy,

            String sortDir,

            int page,

            int size) {

        return findings.searchPage(severity, status, imageId, scanJobId, query, sortBy, sortDir, page, size);

    }



    @Override

    public boolean setStatus(Long findingId, Finding.Status status) {
        return findings.updateStatus(findingId, status);
    }
}
