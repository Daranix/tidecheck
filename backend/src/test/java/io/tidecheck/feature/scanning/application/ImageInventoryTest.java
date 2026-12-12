package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.ScanJob;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ImageInventoryTest {

    private static final UUID IMAGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final ObjectMapper mapper = new ObjectMapper();

    private static ScanJob job(UUID id, String rawJson) {
        ScanJob job = new ScanJob();
        job.id = id;
        job.imageId = IMAGE_ID;
        job.status = ScanJob.Status.COMPLETED;
        job.finishedAt = Instant.parse("2026-01-01T10:00:00Z");
        job.rawReport = rawJson == null ? null : rawJson.getBytes(StandardCharsets.UTF_8);
        return job;
    }

    private ImageInventory inventoryOf(ScanJob... jobs) {
        return ImageInventory.of(IMAGE_ID, "registry.example/app:1.0", List.of(jobs), mapper);
    }

    @Test
    void returnsNameVersionAndTypeFromTheLatestSyftReport() {
        ScanJob job = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[
                  {"name":"zlib","version":"1.3","type":"apk"},
                  {"name":"lodash","version":"4.17.21","type":"npm"}]}}
                """);

        ImageInventory inventory = inventoryOf(job);

        assertTrue(inventory.available());
        assertEquals(job.id, inventory.scanJobId());
        assertEquals(List.of(
                new ImageInventory.Package("zlib", "1.3", "apk"),
                new ImageInventory.Package("lodash", "4.17.21", "npm")),
                inventory.packages());
    }

    @Test
    void unavailableWhenTheImageHasNoScanJobs() {
        ImageInventory inventory = inventoryOf();

        assertFalse(inventory.available());
        assertNull(inventory.scanJobId());
        assertTrue(inventory.packages().isEmpty());
        assertTrue(inventory.reason().contains("syft"));
    }

    @Test
    void unavailableWhenNoStoredScanRanSyft() {
        ScanJob job = job(UUID.randomUUID(), "{\"trivy\":{\"Results\":[]}}");

        ImageInventory inventory = inventoryOf(job);

        assertFalse(inventory.available());
        assertTrue(inventory.reason().contains("syft"));
    }

    @Test
    void unavailableWhenTheLatestSyftRunFailed() {
        ScanJob job = job(UUID.randomUUID(), "{\"syft\":{\"error\":\"syft: exit code 1\"}}");

        ImageInventory inventory = inventoryOf(job);

        assertFalse(inventory.available());
        assertEquals(job.id, inventory.scanJobId());
        assertTrue(inventory.reason().contains("syft: exit code 1"));
    }

    @Test
    void unavailableWhenTheSyftReportHasNoPackages() {
        ScanJob job = job(UUID.randomUUID(), "{\"syft\":{\"artifacts\":[]}}");

        ImageInventory inventory = inventoryOf(job);

        assertFalse(inventory.available());
        assertTrue(inventory.packages().isEmpty());
        assertTrue(inventory.reason().contains("no packages"));
    }

    @Test
    void usesTheNewestJobThatRanSyft() {
        ScanJob older = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[{"name":"old","version":"1.0","type":"deb"}]}}
                """);
        ScanJob newer = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[{"name":"new","version":"2.0","type":"npm"}]}}
                """);

        ImageInventory inventory = inventoryOf(newer, older);

        assertEquals(newer.id, inventory.scanJobId());
        assertEquals(List.of(new ImageInventory.Package("new", "2.0", "npm")), inventory.packages());
    }

    @Test
    void skipsJobsWithoutARawReport() {
        ScanJob newer = job(UUID.randomUUID(), null);
        ScanJob older = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[{"name":"zlib","version":"1.3","type":"apk"}]}}
                """);

        ImageInventory inventory = inventoryOf(newer, older);

        assertTrue(inventory.available());
        assertEquals(older.id, inventory.scanJobId());
    }

    @Test
    void skipsMalformedRawReports() {
        ScanJob newer = job(UUID.randomUUID(), "{not valid json");
        ScanJob older = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[{"name":"zlib","version":"1.3","type":"apk"}]}}
                """);

        ImageInventory inventory = inventoryOf(newer, older);

        assertTrue(inventory.available());
        assertEquals(older.id, inventory.scanJobId());
    }

    @Test
    void deduplicatesIdenticalPackages() {
        ScanJob job = job(UUID.randomUUID(), """
                {"syft":{"artifacts":[
                  {"name":"zlib","version":"1.3","type":"apk"},
                  {"name":"zlib","version":"1.3","type":"apk"}]}}
                """);

        ImageInventory inventory = inventoryOf(job);

        assertEquals(List.of(new ImageInventory.Package("zlib", "1.3", "apk")), inventory.packages());
    }
}
