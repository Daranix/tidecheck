package io.tidecheck.feature.triage.ports.out;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import java.util.List;

/** Outbound port: the triage context only knows this contract, not Panache. */
public interface FindingRepositoryPort {

    List<FindingView> search(
            Finding.Severity severity,
            Finding.Status status,
            Long imageId,
            Long scanJobId,
            String query,
            String sortBy,
            String sortDir);

    FindingPage searchPage(

            Finding.Severity severity,

            Finding.Status status,

            Long imageId,

            Long scanJobId,

            String query,

            String sortBy,

            String sortDir,

            int page,

            int size);



    boolean updateStatus(Long findingId, Finding.Status status);
}
