package io.tidecheck.feature.triage.domain;

/** One scanner's advisory text for a vulnerability. */
public record FindingDescriptionSource(String scanner, String description) {
}
