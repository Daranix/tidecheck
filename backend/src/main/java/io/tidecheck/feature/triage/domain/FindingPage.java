package io.tidecheck.feature.triage.domain;

import java.util.List;

/** One page of findings plus the total count of the filtered result set. */
public record FindingPage(List<FindingView> items, long totalItems) {

    /**
     * Slices {@code all} with a zero-based {@code offset} and a {@code limit}, clamping both to
     * sane values. The total always describes the whole list, never just the returned page, so
     * callers can page without losing the declared total.
     */
    public static FindingPage of(List<FindingView> all, int offset, int limit) {
        int resolvedOffset = Math.max(0, offset);
        int resolvedLimit = Math.max(1, limit);
        int from = Math.min(resolvedOffset, all.size());
        int to = Math.min(from + resolvedLimit, all.size());
        return new FindingPage(List.copyOf(all.subList(from, to)), all.size());
    }
}
