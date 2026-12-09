package io.tidecheck.feature.reporting.application;

import io.tidecheck.feature.reporting.domain.ReportType;
import java.util.Locale;
import java.util.UUID;

/** Inbound port: renders one scan job as a PDF report. */
public interface ReportUseCase {

    byte[] render(UUID scanJobId, ReportType type, Locale locale);
}
