package io.tidecheck.feature.scanning.domain;

import io.tidecheck.domain.Image;
import java.util.UUID;

public record ImageScanOverview(
        UUID imageId,
        String reference,
        String architecture,
        Image.SourceType sourceType,
        long scanCount,
        long openFindings,
        long criticalFindings,
        long highFindings,
        JobView lastJob) {
}
