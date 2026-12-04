package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.domain.ScanJob;

public record StatusSlice(ScanJob.Status status, long count) {
}
