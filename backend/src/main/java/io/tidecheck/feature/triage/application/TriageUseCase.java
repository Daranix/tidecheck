package io.tidecheck.feature.triage.application;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import java.util.List;

/** Inbound port of the triage context. */
public interface TriageUseCase {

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



    boolean setStatus(Long findingId, Finding.Status status);
}
