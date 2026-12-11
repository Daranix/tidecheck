package io.tidecheck.feature.scanning.application;

import io.tidecheck.feature.scanning.domain.LogChunk;
import io.tidecheck.feature.scanning.domain.ScanLogLevel;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Appends per-job scan progress lines to disk and serves incremental byte-offset slices
 * so the UI can tail running and completed scans in real time.
 */
@ApplicationScoped
public class ScanLogService {

    /** Maximum bytes returned by one read so a huge log never floods a caller. */
    static final int MAX_READ_BYTES = 256 * 1024;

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
            int remaining = (int) Math.min(length - safeOffset, MAX_READ_BYTES);
            byte[] buf = new byte[remaining];
            raf.readFully(buf);
            return new LogChunk(safeOffset + remaining, new String(buf, StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            return new LogChunk(offset, "");
        }
    }

    /**
     * Reads the log either from a byte offset or as a tail of the most recent matching lines.
     * A {@code level} is a minimum severity; {@code tail} counts matching lines from the end.
     */
    public LogChunk read(UUID jobId, long offset, Integer tailLines, String level) {
        ScanLogLevel minimum = ScanLogLevel.parse(level);
        if (tailLines != null && tailLines > 0) {
            return readTail(jobId, tailLines, minimum);
        }
        LogChunk chunk = readFrom(jobId, offset);
        return minimum == null
                ? chunk
                : new LogChunk(chunk.offset(), filterByLevel(chunk.content(), minimum));
    }

    /** Returns the last {@code maxLines} lines, keeping the end offset for further reads. */
    public LogChunk readTail(UUID jobId, int maxLines) {
        return readTail(jobId, maxLines, null);
    }

    private LogChunk readTail(UUID jobId, int maxLines, ScanLogLevel minimum) {
        Path file = logFile(jobId);
        if (!Files.exists(file)) {
            return new LogChunk(0L, "");
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long length = raf.length();
            if (maxLines <= 0) {
                return new LogChunk(length, "");
            }
            long start = Math.max(0L, length - MAX_READ_BYTES);
            raf.seek(start);
            byte[] buf = new byte[(int) (length - start)];
            raf.readFully(buf);
            List<String> lines = new ArrayList<>(List.of(
                    new String(buf, StandardCharsets.UTF_8).split("\\R", -1)));
            if (start > 0 && !lines.isEmpty()) {
                // The first line may be cut by the read window.
                lines.removeFirst();
            }
            List<String> selected = new ArrayList<>();
            for (int index = lines.size() - 1; index >= 0 && selected.size() < maxLines; index--) {
                String line = lines.get(index);
                if (line.isEmpty() || (minimum != null && !minimum.includes(ScanLogLevel.ofLine(line)))) {
                    continue;
                }
                selected.add(line);
            }
            Collections.reverse(selected);
            String content = selected.isEmpty() ? "" : String.join("\n", selected) + "\n";
            return new LogChunk(length, content);
        } catch (IOException ignored) {
            return new LogChunk(0L, "");
        }
    }

    private static String filterByLevel(String content, ScanLogLevel minimum) {
        if (content == null || content.isEmpty()) {
            return "";
        }
        StringBuilder filtered = new StringBuilder();
        for (String line : content.split("\\R")) {
            if (!line.isEmpty() && minimum.includes(ScanLogLevel.ofLine(line))) {
                filtered.append(line).append('\n');
            }
        }
        return filtered.toString();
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
}
