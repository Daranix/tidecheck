package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
import java.util.List;

/** Finished jobs of a time window plus the per-scanner outcomes derived from their reports. */
public record FinishedWindow(List<JobView> jobs, List<ScannerOutcomes.Entry> scannerOutcomes) {
}
