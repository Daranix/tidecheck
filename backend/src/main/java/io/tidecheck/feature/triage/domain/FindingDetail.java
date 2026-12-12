package io.tidecheck.feature.triage.domain;

import java.util.Objects;

/**
 * Full detail of one finding plus the enrichment that is available for it.
 *
 * <p>Enrichment fields are nullable on purpose: a source that does not exist yet (CVSS, EPSS, KEV
 * or the fixed version) stays {@code null} instead of being invented. {@link #of(FindingView)}
 * builds a detail with no enrichment, which is what the current repository can supply.
 */
public record FindingDetail(
        FindingView finding,
        Double cvss,
        Double epss,
        Boolean kev,
        String fixedVersion) {

    public FindingDetail {
        Objects.requireNonNull(finding, "finding");
    }

    /** Detail with only the data the finding itself carries: no enrichment is available. */
    public static FindingDetail of(FindingView finding) {
        return new FindingDetail(finding, null, null, null, finding.fixedVersion());
    }
}
