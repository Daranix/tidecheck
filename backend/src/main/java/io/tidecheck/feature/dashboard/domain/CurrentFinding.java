package io.tidecheck.feature.dashboard.domain;

import java.util.UUID;

/**
 * One non-ignored finding row tagged with the image and scan job that produced it.
 * Used to derive the distinct current findings per image.
 */
public record CurrentFinding(UUID imageId, UUID scanJobId, String vulnId, String component) {
}
