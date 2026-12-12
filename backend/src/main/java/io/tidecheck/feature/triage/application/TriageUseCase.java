package io.tidecheck.feature.triage.application;

import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import java.util.List;
import java.util.Optional;

/** Inbound port of the triage context. */
public interface TriageUseCase {

    List<FindingView> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir);

    FindingPage searchPage(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size);

    FindingAggregate summarize(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query);

    Optional<FindingDetail> findDetail(UUID findingId);

    boolean updateTriage(UUID findingId, Boolean ignored, String note);
}
