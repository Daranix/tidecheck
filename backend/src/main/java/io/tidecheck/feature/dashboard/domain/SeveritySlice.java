package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;

public record SeveritySlice(Finding.Severity severity, long count, int percent) {
}
