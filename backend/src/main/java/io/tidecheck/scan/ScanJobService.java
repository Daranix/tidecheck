package io.tidecheck.scan;

import io.tidecheck.domain.ScanJob;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;

@ApplicationScoped
public class ScanJobService {

    @Transactional
    public ScanJob enqueue(Long imageId, List<String> scanners, String triggeredBy, Long scheduleId) {
        if (scanners == null || scanners.isEmpty()) {
            throw new IllegalArgumentException("At least one scanner is required");
        }
        ScanJob job = new ScanJob();
        job.imageId = imageId;
        job.scheduleId = scheduleId;
        job.scanners = scanners.toArray(String[]::new);
        job.triggeredBy = triggeredBy == null ? "user" : triggeredBy;
        job.persist();
        return job;
    }

    @Transactional
    public List<ScanJob> claimQueued(int limit) {
        List<ScanJob> jobs = ScanJob.find(
                        "status", ScanJob.Status.QUEUED, io.quarkus.panache.common.Sort.by("id"))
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
        return ScanJob.findAll(io.quarkus.panache.common.Sort.by("id").descending())
                .page(0, limit)
                .list();
    }

    public List<ScanJob> historyBySchedule(Long scheduleId) {
        return ScanJob.find("scheduleId", scheduleId,
                        io.quarkus.panache.common.Sort.by("id").descending())
                .page(0, 100)
                .list();
    }

    public List<ScanJob> history(Long imageId) {
        var sort = io.quarkus.panache.common.Sort.by("id").descending();
        if (imageId == null) {
            return ScanJob.findAll(sort).page(0, 100).list();
        }
        return ScanJob.find("imageId", imageId, sort).page(0, 100).list();
    }

    public record JobView(
            Long id,
            Long imageId,
            Long scheduleId,
            ScanJob.Status status,
            List<String> scanners,
            String triggeredBy,
            String errorMessage,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt) {

        public static JobView from(ScanJob job) {
            return new JobView(
                    job.id,
                    job.imageId,
                    job.scheduleId,
                    job.status,
                    List.of(job.scanners),
                    job.triggeredBy,
                    job.errorMessage,
                    job.createdAt,
                    job.startedAt,
                    job.finishedAt);
        }
    }
}
