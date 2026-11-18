package io.tidecheck.scan;

import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@ApplicationScoped
public class ScanJobService {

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
        job.errorMessage = warnings == null || warnings.isEmpty()
                ? null
                : String.join(" | ", warnings);
        job.finishedAt = Instant.now();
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
        Sort sort = Sort.by("id").descending();
        if (imageId == null) {
            return ScanJob.findAll(sort).page(0, 100).list();
        }
        return ScanJob.find("imageId", sort, imageId).page(0, 100).list();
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
