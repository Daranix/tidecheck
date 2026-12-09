package io.tidecheck.feature.reporting.application;

import io.tidecheck.feature.reporting.domain.ReportType;
import java.util.Locale;
import java.util.UUID;

/** Inbound port: renders one code analysis job as a PDF report. */
public interface CodeReportUseCase {

    byte[] renderCodeAnalysis(UUID codeRepositoryId, UUID codeAnalysisJobId, ReportType type, Locale locale);
}
