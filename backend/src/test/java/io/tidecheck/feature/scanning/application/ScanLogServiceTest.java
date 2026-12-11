package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.scanning.domain.LogChunk;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ScanLogServiceTest {

    private Path logDir;
    private ScanLogService service;
    private final UUID jobId = UUID.randomUUID();

    @BeforeEach
    void setUp() throws IOException {
        logDir = Files.createTempDirectory("tidecheck-scan-logs");
        service = new ScanLogService(logDir.toString());
    }

    @AfterEach
    void tearDown() throws IOException {
        try (var files = Files.walk(logDir)) {
            files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort cleanup of the scratch directory.
                }
            });
        }
    }

    private void seed() {
        service.append(jobId, "Starting scan");
        service.append(jobId, "WARN: registry slow");
        service.append(jobId, "Running scanner: trivy");
        service.append(jobId, "ERROR: trivy exploded");
    }

    private static String withoutTimestamps(String content) {
        return content.replace("\r\n", "\n").replaceAll("(?m)^\\[[^\\]]+] ", "");
    }

    @Test
    void offsetReadsStillReturnTheWholeContentFromTheOffset() {
        seed();

        LogChunk all = service.readFrom(jobId, 0L);

        assertTrue(all.content().contains("Starting scan"));
        assertTrue(all.content().contains("ERROR: trivy exploded"));
        assertEquals(Files.exists(logDir.resolve("job-" + jobId + ".log")), true);
        LogChunk rest = service.readFrom(jobId, all.offset());
        assertEquals("", rest.content());
        assertEquals(all.offset(), rest.offset());
    }

    @Test
    void missingLogFileReadsAsEmpty() {
        LogChunk chunk = service.readTail(jobId, 10);

        assertEquals(0L, chunk.offset());
        assertEquals("", chunk.content());
    }

    @Test
    void tailReturnsOnlyTheLastLines() {
        seed();

        LogChunk tail = service.readTail(jobId, 2);

        assertEquals(
                "Running scanner: trivy\nERROR: trivy exploded\n",
                withoutTimestamps(tail.content()));
    }

    @Test
    void levelFilterKeepsOnlyTheRequestedSeverityAndAbove() {
        seed();

        LogChunk warn = service.read(jobId, 0L, null, "WARN");

        assertEquals(
                "WARN: registry slow\nERROR: trivy exploded\n",
                withoutTimestamps(warn.content()));
    }

    @Test
    void tailAndLevelCombineAsTheLastMatchingLines() {
        seed();

        LogChunk chunk = service.read(jobId, 0L, 2, "WARN");

        assertEquals(
                "WARN: registry slow\nERROR: trivy exploded\n",
                withoutTimestamps(chunk.content()));
    }

    @Test
    void tailReportsTheEndOffsetSoAClientCanContinueFromThere() {
        seed();

        LogChunk tail = service.readTail(jobId, 1);

        assertEquals(Files.exists(logDir.resolve("job-" + jobId + ".log")), true);
        assertTrue(tail.offset() > 0);
    }
}
