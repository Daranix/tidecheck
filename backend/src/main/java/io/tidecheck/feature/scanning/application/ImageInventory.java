package io.tidecheck.feature.scanning.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.ScanJob;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Package inventory (SBOM) of an image, read from the raw syft report stored on a scan job.
 *
 * <p>The newest scan job that actually ran syft defines the inventory: an older successful
 * report is not presented as current when the latest syft run failed. Nothing is fabricated:
 * when no syft report is stored the result is {@code available=false} with the reason.
 */
public record ImageInventory(
        UUID imageId,
        String imageReference,
        boolean available,
        String reason,
        UUID scanJobId,
        Instant scannedAt,
        List<Package> packages) {

    public record Package(String name, String version, String type) {
    }

    public ImageInventory {
        packages = packages == null ? List.of() : List.copyOf(packages);
    }

    public static ImageInventory of(
            UUID imageId, String imageReference, List<ScanJob> jobs, ObjectMapper json) {
        for (ScanJob job : jobs == null ? List.<ScanJob>of() : jobs) {
            JsonNode raw = parse(job.rawReport, json);
            JsonNode syft = raw == null ? null : raw.get("syft");
            if (syft == null || syft.isNull()) {
                continue;
            }
            Instant scannedAt = job.finishedAt != null ? job.finishedAt : job.startedAt;
            if (syft.hasNonNull("error")) {
                return unavailable(imageId, imageReference, job.id, scannedAt,
                        "syft scanner failed in scan job " + job.id + ": " + syft.get("error").asText());
            }
            List<Package> packages = packages(syft.get("artifacts"));
            if (packages.isEmpty()) {
                return unavailable(imageId, imageReference, job.id, scannedAt,
                        "syft report in scan job " + job.id + " contains no packages");
            }
            return new ImageInventory(
                    imageId, imageReference, true, null, job.id, scannedAt, packages);
        }
        return unavailable(imageId, imageReference, null, null,
                "No syft SBOM data is stored for this image. Run a scan that includes the syft scanner.");
    }

    private static List<Package> packages(JsonNode artifacts) {
        Map<String, Package> unique = new LinkedHashMap<>();
        if (artifacts == null || !artifacts.isArray()) {
            return List.of();
        }
        for (JsonNode artifact : artifacts) {
            String name = text(artifact, "name");
            if (name == null) {
                continue;
            }
            Package entry = new Package(name, text(artifact, "version"), text(artifact, "type"));
            unique.putIfAbsent(entry.name() + '\u0000' + entry.version() + '\u0000' + entry.type(), entry);
        }
        return new ArrayList<>(unique.values());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static JsonNode parse(byte[] rawReport, ObjectMapper json) {
        if (rawReport == null || rawReport.length == 0) {
            return null;
        }
        try {
            return json.readTree(rawReport);
        } catch (Exception exception) {
            // A malformed report is skipped; an older readable one may still hold the inventory.
            return null;
        }
    }

    private static ImageInventory unavailable(
            UUID imageId, String imageReference, UUID scanJobId, Instant scannedAt, String reason) {
        return new ImageInventory(
                imageId, imageReference, false, reason, scanJobId, scannedAt, List.of());
    }
}
