package io.tidecheck.feature.triage.domain;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.domain.Finding;
import java.time.Instant;

/** Read model of a normalized finding, owned by the triage context. */
public record FindingView(
        UUID id,
        UUID scanJobId,
        String scanner,
        String vulnId,
        Finding.Severity severity,
        String component,
        String version,
        String detail,
        Finding.Status status,
        Instant createdAt) {
}
