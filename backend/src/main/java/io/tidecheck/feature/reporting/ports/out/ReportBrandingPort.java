package io.tidecheck.feature.reporting.ports.out;

import io.tidecheck.feature.reporting.domain.Branding;

/** Outbound port: current operator-configured report branding. */
public interface ReportBrandingPort {

    Branding current();
}
