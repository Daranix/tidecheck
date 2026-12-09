package io.tidecheck.feature.reporting.ports.out;

import io.tidecheck.feature.reporting.domain.CodeReportSource;
import java.util.Optional;
import java.util.UUID;

/** Outbound port: reads the persisted state of one code analysis job. */
public interface CodeReportDataPort {

    Optional<CodeReportSource> load(UUID codeRepositoryId, UUID codeAnalysisJobId);
}
