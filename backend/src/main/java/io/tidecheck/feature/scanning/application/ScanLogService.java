package io.tidecheck.feature.scanning.application;

import java.util.UUID;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Appends per-job scan progress lines to disk and serves incremental byte-offset slices
 * so the UI can tail running and completed scans in real time.
 */
@ApplicationScoped
public class ScanLogService {

    private final Path logDir;

    @Inject
    public ScanLogService(
            @ConfigProperty(name = "tidecheck.scans.log-dir", defaultValue = "scan-logs") String logDir) {
        this.logDir = Path.of(logDir);
    }

    public synchronized void append(UUID jobId, String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        try {
            Files.createDirectories(logDir);
            String line = "[" + Instant.now() + "] " + message.stripTrailing() + System.lineSeparator();
            Files.writeString(
                    logFile(jobId),
                    line,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // Logging must not abort a scan job.
        }
    }

    public LogChunk readFrom(UUID jobId, long offset) {
        Path file = logFile(jobId);
        if (!Files.exists(file)) {
            return new LogChunk(0L, "");
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long length = raf.length();
            long safeOffset = Math.max(0L, Math.min(offset, length));
            raf.seek(safeOffset);
            int remaining = (int) Math.min(length - safeOffset, 256 * 1024);
            byte[] buf = new byte[remaining];
            raf.readFully(buf);
            return new LogChunk(safeOffset + remaining, new String(buf, StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            return new LogChunk(offset, "");
        }
    }

    public void delete(UUID jobId) {
        try {
            Files.deleteIfExists(logFile(jobId));
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }

    private Path logFile(UUID jobId) {
        return logDir.resolve("job-" + jobId + ".log");
    }

    public record LogChunk(long offset, String content) {
    }
}
