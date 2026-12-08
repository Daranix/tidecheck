package io.tidecheck.feature.scanning.domain;

import io.tidecheck.domain.Finding;
import java.util.List;

public record ScanFindingPage(List<Finding> items, long totalItems) {
}
