package io.tidecheck.feature.triage.ports.out;

import java.util.Optional;
import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import java.util.List;

/** Outbound port: the triage context only knows this contract, not Panache. */
public interface FindingRepositoryPort {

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

    /** One finding with every enrichment source that is available; empty when the id is unknown. */
    Optional<FindingDetail> findDetail(UUID findingId);

    boolean updateTriage(UUID findingId, Boolean ignored, String note);
}
