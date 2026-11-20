package io.tidecheck.scan;

import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;

@ApplicationScoped
public class ScanJobService {

    public static final int DEFAULT_HISTORY_LIMIT = 100;
    public static final int MAX_HISTORY_LIMIT = 200;

    private static final Logger LOG = Logger.getLogger(ScanJobService.class);
    private static final Set<String> SUPPORTED_SCANNERS = Set.of("trivy", "grype", "syft", "dockle");

    @Transactional
    public ScanJob enqueue(Long imageId, List<String> scanners, String triggeredBy, Long scheduleId) {
        if (imageId == null || imageId <= 0) {
            throw new IllegalArgumentException("Valid imageId is required");
        }
        if (Image.findById(imageId) == null) {
            throw new IllegalArgumentException("Image not found: " + imageId);
        }
        List<String> normalized = normalizeScanners(scanners);
        ScanJob job = new ScanJob();
        job.imageId = imageId;
        job.scheduleId = scheduleId;
        job.scanners = normalized.toArray(String[]::new);
        job.triggeredBy = triggeredBy == null || triggeredBy.isBlank() ? "user" : triggeredBy;
        job.persist();
        return job;
    }

    public static List<String> normalizeScanners(List<String> scanners) {
        if (scanners == null || scanners.isEmpty()) {
            throw new IllegalArgumentException("At least one scanner is required");
        }
        List<String> normalized = scanners.stream()
                .filter(Objects::nonNull)
                .map(value -> value.trim().toLowerCase())
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("At least one scanner is required");
        }
        for (String scanner : normalized) {
            if (!SUPPORTED_SCANNERS.contains(scanner)) {
                throw new IllegalArgumentException("Unsupported scanner: " + scanner);
            }
        }
        return normalized;
    }

    @Transactional
    public List<ScanJob> claimQueued(int limit) {
        List<ScanJob> jobs = ScanJob.find(
                        "status = ?1", Sort.by("id"),
                        ScanJob.Status.QUEUED)
                .page(0, limit)
                .list();
        for (ScanJob job : jobs) {
            job.status = ScanJob.Status.RUNNING;
            job.startedAt = Instant.now();
        }
        return jobs;
    }

    @Transactional
    public void finish(Long jobId, byte[] rawReport, boolean succeeded, List<String> warnings) {
        ScanJob job = ScanJob.findById(jobId);
        if (job == null) {
            return;
        }
        job.rawReport = rawReport;
        job.status = succeeded ? ScanJob.Status.COMPLETED : ScanJob.Status.FAILED;
        job.errorMessage = ScanDiagnostics.join(warnings);
        job.finishedAt = Instant.now();
    }

    /** Marks every job left {@code RUNNING} by a previous process as failed. */
    @Transactional
    public int recoverStale() {
        List<ScanJob> running = ScanJob.find("status", ScanJob.Status.RUNNING).list();
        if (running.isEmpty()) {
            return 0;
        }
        Instant now = Instant.now();
        for (ScanJob job : running) {
            job.status = ScanJob.Status.FAILED;
            job.errorMessage = ScanDiagnostics.sanitize(
                    "interrupted: application restarted before the scan finished");
            job.finishedAt = now;
        }
        LOG.warnf("Marked %d interrupted scan job(s) as FAILED", running.size());
        return running.size();
    }

    /** Newest job per image, resolved with a single query ({@code max(id)} is monotonic). */
    public List<ScanJob> latestByImage() {
        return ScanJob.getEntityManager()
                .createQuery("""
                        select j from ScanJob j
                        where j.id in (select max(i.id) from ScanJob i group by i.imageId)
                        """, ScanJob.class)
                .getResultList();
    }

    /** Number of jobs per image, resolved with a single grouped query. */
    public Map<Long, Long> countsByImage() {
        List<Object[]> rows = ScanJob.getEntityManager()
                .createQuery("select j.imageId, count(j) from ScanJob j group by j.imageId", Object[].class)
                .getResultList();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : rows) {
            if (row != null && row.length >= 2
                    && row[0] instanceof Number imageId
                    && row[1] instanceof Number count) {
                counts.put(imageId.longValue(), count.longValue());
            }
        }
        return counts;
    }

    public List<ScanJob> recent(int limit) {
        return ScanJob.findAll(Sort.by("id").descending())
                .page(0, limit)
                .list();
    }

    public List<ScanJob> historyBySchedule(Long scheduleId) {
        return ScanJob.find("scheduleId", Sort.by("id").descending(), scheduleId)
                .page(0, 100)
                .list();
    }

    public List<ScanJob> history(Long imageId) {
        return history(imageId, DEFAULT_HISTORY_LIMIT);
    }

    public List<ScanJob> history(Long imageId, int limit) {
        return history(imageId, limit, null, null);
    }

    public List<ScanJob> history(Long imageId, int limit, String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "id" -> "id";
            case "status" -> "status";
            case "started" -> "startedAt";
            case "trigger" -> "triggeredBy";
            case "failureReason" -> "errorMessage";
            default -> "id";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        Sort sort = Sort.by(field, direction);
        int pageSize = clampHistoryLimit(limit);
        if (imageId == null) {
            return ScanJob.findAll(sort).page(0, pageSize).list();
        }
        return ScanJob.find("imageId", sort, imageId).page(0, pageSize).list();
    }

    /** Removes all finished (COMPLETED/FAILED) scan jobs and their findings for an image. */
    @Transactional
    public List<Long> clearFinishedForImage(Long imageId) {
        List<ScanJob.Status> finishedStatuses = List.of(ScanJob.Status.COMPLETED, ScanJob.Status.FAILED);
        List<Long> jobIds = ScanJob.<ScanJob>list("imageId = ?1 and status in ?2", imageId, finishedStatuses)
                .stream()
                .map(job -> job.id)
                .toList();
        if (jobIds.isEmpty()) {
            return List.of();
        }
        Finding.delete("scanJobId in ?1", jobIds);
        ScanJob.delete("id in ?1", jobIds);
        return jobIds;
    }

    public static int clampHistoryLimit(int limit) {
        return Math.max(1, Math.min(MAX_HISTORY_LIMIT, limit));
    }

    /** Batch-resolves image references for a list of jobs without N+1 queries. */
    public Map<Long, String> imageReferencesFor(List<ScanJob> jobs) {
        Set<Long> imageIds = jobs.stream()
                .map(job -> job.imageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (imageIds.isEmpty()) {
            return Map.of();
        }
        return Image.<Image>list("id in ?1", imageIds).stream()
                .collect(Collectors.toMap(image -> image.id, image -> image.reference, (a, b) -> a));
    }

    public record JobView(
            Long id,
            Long imageId,
            String imageReference,
            Long scheduleId,
            ScanJob.Status status,
            List<String> scanners,
            String triggeredBy,
            String errorMessage,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt) {
    }
}
