package io.tidecheck.feature.reporting.ports.out;

import io.tidecheck.feature.reporting.domain.ScanReportSource;
import java.util.Optional;
import java.util.UUID;

/** Outbound port: reads the persisted state of one scan job. */
public interface ScanReportDataPort {

    Optional<ScanReportSource> load(UUID scanJobId);
}
