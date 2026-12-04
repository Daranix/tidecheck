package io.tidecheck.feature.dashboard.domain;

import java.util.List;

public record SeverityBreakdown(long total, List<SeveritySlice> slices) {
}
