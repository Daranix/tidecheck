package io.tidecheck.feature.dashboard.domain;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Raw material for the distinct current-findings aggregate: the latest completed scan job
 * per image (findings from any older scan are superseded) and every non-ignored finding row.
 */
public record CurrentFindings(
        Map<UUID, UUID> latestCompletedJobByImage,
        List<CurrentFinding> findings) {
}
