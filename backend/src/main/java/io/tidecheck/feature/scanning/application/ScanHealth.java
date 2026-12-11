package io.tidecheck.feature.scanning.application;

import com.fasterxml.jackson.databind.JsonNode;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.domain.ScannerOutcomes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Health snapshot of the scan pipeline: RUNNING jobs past the stale timeout, FAILED jobs
 * whose failure was a findings-persistence error, and scanners that failed in recent jobs.
 *
 * <p>Scanner failures are derived from each job's raw report, so a persistence failure (which
 * stores no report) never counts its scanners as failed.
 */
public record ScanHealth(
        List<StuckJob> stuckJobs,
        List<PersistenceFailure> persistenceFailures,
        List<ScannerFailure> failingScanners) {

    public record StuckJob(
            UUID jobId, UUID imageId, String imageReference, String workerId, Instant startedAt) {
    }

    public record PersistenceFailure(
            UUID jobId, UUID imageId, String imageReference, String errorMessage, Instant finishedAt) {
    }

    public record ScannerFailure(String scanner, long failedCount, Instant lastFailedAt) {
    }

    static final int MAX_MESSAGE_LENGTH = 500;

    private static final List<String> PERSISTENCE_MARKERS = List.of(
            "unable to persist",
            "sqlite_busy",
            "sqlite_locked",
            "database is locked",
            "database table is locked");

    public ScanHealth {
        stuckJobs = stuckJobs == null ? List.of() : List.copyOf(stuckJobs);
        persistenceFailures = persistenceFailures == null ? List.of() : List.copyOf(persistenceFailures);
        failingScanners = failingScanners == null ? List.of() : List.copyOf(failingScanners);
    }

    public static ScanHealth of(
            List<ScanJob> running,
            List<ScanJob> recent,
            Map<UUID, String> imageReferences,
            Map<UUID, JsonNode> artifacts,
            Instant now,
            Duration staleTimeout) {
        Map<UUID, String> references = imageReferences == null ? Map.of() : imageReferences;
        Map<UUID, JsonNode> reports = artifacts == null ? Map.of() : artifacts;

        List<StuckJob> stuck = new ArrayList<>();
        for (ScanJob job : safe(running)) {
            if (ScanJobService.isTimedOut(job, now, staleTimeout)) {
                stuck.add(new StuckJob(
                        job.id, job.imageId, references.get(job.imageId), job.workerId, job.startedAt));
            }
        }

        List<PersistenceFailure> persistenceFailures = new ArrayList<>();
        Map<String, ScannerFailure> scannerFailures = new LinkedHashMap<>();
        for (ScanJob job : safe(recent)) {
            if (job.status == ScanJob.Status.FAILED && isPersistenceError(job.errorMessage)) {
                persistenceFailures.add(new PersistenceFailure(
                        job.id, job.imageId, references.get(job.imageId),
                        truncate(job.errorMessage), job.finishedAt));
            }
            JsonNode raw = reports.get(job.id);
            if (raw == null || raw.isNull()) {
                continue;
            }
            Instant failedAt = job.finishedAt != null ? job.finishedAt : job.startedAt;
            for (ScannerOutcomes.Entry entry : ScannerOutcomes.from(job.scanners, job.status, raw)) {
                if (entry.status() != ScanJob.Status.FAILED) {
                    continue;
                }
                scannerFailures.merge(
                        entry.scanner(),
                        new ScannerFailure(entry.scanner(), 1, failedAt),
                        (existing, incoming) -> new ScannerFailure(
                                existing.scanner(),
                                existing.failedCount() + incoming.failedCount(),
                                latest(existing.lastFailedAt(), incoming.lastFailedAt())));
            }
        }

        List<ScannerFailure> failing = new ArrayList<>(scannerFailures.values());
        failing.sort(Comparator.comparingLong(ScannerFailure::failedCount).reversed()
                .thenComparing(ScannerFailure::scanner));
        return new ScanHealth(stuck, persistenceFailures, failing);
    }

    static boolean isPersistenceError(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        for (String marker : PERSISTENCE_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static Instant latest(Instant first, Instant second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return second.isAfter(first) ? second : first;
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= MAX_MESSAGE_LENGTH
                ? message
                : message.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
    }
}
