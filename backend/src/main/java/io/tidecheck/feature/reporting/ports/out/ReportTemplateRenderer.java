package io.tidecheck.feature.reporting.ports.out;

import io.tidecheck.feature.reporting.domain.ReportModel;

/** Outbound port: renders the report model into a self-contained HTML document. */
public interface ReportTemplateRenderer {

    String render(ReportModel model);
}
