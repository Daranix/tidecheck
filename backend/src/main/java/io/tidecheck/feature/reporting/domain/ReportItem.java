package io.tidecheck.feature.reporting.domain;

import io.tidecheck.feature.scanning.domain.Severity;

/** Common shape of every finding projected into a report, whatever its origin. */
public interface ReportItem {

    Severity severity();

    boolean ignored();

    String note();
}
