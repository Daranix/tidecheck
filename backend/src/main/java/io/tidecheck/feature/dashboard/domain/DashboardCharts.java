package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import java.util.List;

/** Precomputed series so the SPA renders charts without aggregating raw data. */
public record DashboardCharts(
        SeverityBreakdown severity,
        ScanStatusBreakdown scanStatus,
        List<ScannerActivity> scannerActivity) {
}
