package io.tidecheck.feature.reporting.ports.out;

import io.tidecheck.feature.reporting.domain.CodeReportModel;
import io.tidecheck.feature.reporting.domain.ReportModel;

/** Outbound port: renders a report model into a self-contained HTML document. */
public interface ReportTemplateRenderer {

    String render(ReportModel model);

    String render(CodeReportModel model);
}
