package io.tidecheck.feature.codeanalysis.domain;

import java.util.List;

/** Result of the connectivity check: an unreachable remote is reported, not thrown. */
public record GitConnectivity(
        String gitUrl,
        boolean reachable,
        String defaultBranch,
        List<String> branches,
        String message) {
}
