package io.tidecheck.feature.triage.domain;

import java.util.List;

/** One database page of findings plus the total count. */
public record FindingPage(List<FindingView> items, long totalItems) {
}
