package io.tidecheck.feature.reporting.ports.out;

/** Outbound port: converts a fully rendered HTML document into PDF bytes. */
public interface ReportPdfRenderer {

    byte[] render(String html);
}
