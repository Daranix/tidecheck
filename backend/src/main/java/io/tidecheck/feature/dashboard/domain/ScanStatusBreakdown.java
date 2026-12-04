package io.tidecheck.feature.dashboard.domain;

import java.util.List;

public record ScanStatusBreakdown(long total, int successRate, List<StatusSlice> slices) {
}
