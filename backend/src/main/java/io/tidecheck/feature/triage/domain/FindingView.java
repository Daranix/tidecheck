package io.tidecheck.feature.triage.domain;

import java.util.List;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.domain.Finding;
import java.time.Instant;

/**
 * Read model of a normalized finding, owned by the triage context.
 *
 * <p>{@code detail} is this finding's scanner text; {@code sources} carries every scanner's
 * description for the same vulnerability so the UI can expand them.
 */
public record FindingView(
        UUID id,
        UUID scanJobId,
        String scanner,
        String vulnId,
        Finding.Severity severity,
        String component,
        String version,
        String fixedVersion,
        String detail,
        List<FindingDescriptionSource> sources,
        boolean ignored,
        String note,
        Instant createdAt) {

    public FindingView {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
