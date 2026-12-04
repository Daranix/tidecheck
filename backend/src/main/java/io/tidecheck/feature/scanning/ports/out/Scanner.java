package io.tidecheck.feature.scanning.ports.out;

import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.domain.ScanReport;
/** Strategy for one pinned scanner binary. Implementations never download at runtime. */
public interface Scanner {

    String name();

    ScanReport scan(ScanTarget target);
}
