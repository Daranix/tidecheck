package io.tidecheck.feature.dashboard.domain;

import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.domain.ScanJob;
import java.util.Map;

public record ScannerActivity(String scanner, long total, Map<ScanJob.Status, Long> counts) {
}
