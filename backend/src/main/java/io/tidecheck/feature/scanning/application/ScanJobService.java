package io.tidecheck.feature.scanning.application;

import io.tidecheck.api.PageView;
import io.tidecheck.datasource.SqliteBusyRetry;
import io.tidecheck.domain.UuidValues;
import java.util.UUID;
import io.tidecheck.feature.scheduling.application.WorkerIdentity;
import io.tidecheck.feature.scanning.domain.ScanOutcome;
import io.tidecheck.feature.scanning.domain.ScanQueued;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class ScanJobService {

    public static final int DEFAULT_HISTORY_LIMIT = 100;
    public static final int MAX_HISTORY_LIMIT = 200;

    private static final Logger LOG = Logger.getLogger(ScanJobService.class);
    public static final Set<String> SUPPORTED_SCANNERS = Set.of("trivy", "grype", "syft", "dockle");
    private static final Duration DEFAULT_STALE_TIMEOUT = Duration.ofHours(2);

    /** Statuses that own the image's single active scan slot (partial unique index). */
    public static final List<ScanJob.Status> ACTIVE_STATUSES =
            List.of(ScanJob.Status.QUEUED, ScanJob.Status.RUNNING);

    /** Recorded on a job cancelled because a newer scan was launched for the same image. */
    public static final String SUPERSEDED_NOTE =
            "superseded: a newer scan was launched for this image";

    /**
     * Runs one write attempt inside a brand new transaction. A busy attempt is rolled back, so
     * the retry must never reuse its transaction; this is the same boundary
     * {@link FindingsWriter} relies on for findings.
     */
    @FunctionalInterface
    interface NewTransaction {
        <T> T call(Supplier<T> work);
    }

    private static final NewTransaction QUARKUS_NEW_TRANSACTION = new NewTransaction() {
        @Override
        public <T> T call(Supplier<T> work) {
            return QuarkusTransaction.requiringNew().call(work::get);
        }
    };

    private final WorkerIdentity workerIdentity;
    private final Event<ScanQueued> scanQueued;
    /** RUNNING jobs older than this are considered stuck; non-positive disables the sweep. */
    private final Duration staleTimeout;
    private final SqliteBusyRetry retry;
    private final NewTransaction transactions;
    /** This instance's in-memory runs, cancelled locally when their job is superseded. */
    private final ScanRunRegistry runs;

    @Inject
    public ScanJobService(
            WorkerIdentity workerIdentity,
            Event<ScanQueued> scanQueued,
            @ConfigProperty(name = "tidecheck.scan.stale-timeout", defaultValue = "PT30M")
            Duration staleTimeout,
            SqliteBusyRetry retry,
            ScanRunRegistry runs) {
        this(workerIdentity, scanQueued, staleTimeout, retry, QUARKUS_NEW_TRANSACTION, runs);
    }

    ScanJobService(
            WorkerIdentity workerIdentity,
            Event<ScanQueued> scanQueued,
            Duration staleTimeout,
            SqliteBusyRetry retry,
            NewTransaction transactions) {
        this(workerIdentity, scanQueued, staleTimeout, retry, transactions, new ScanRunRegistry());
    }

    ScanJobService(
            WorkerIdentity workerIdentity,
            Event<ScanQueued> scanQueued,
            Duration staleTimeout,
            SqliteBusyRetry retry,
            NewTransaction transactions,
            ScanRunRegistry runs) {
        this.workerIdentity = workerIdentity;
        this.scanQueued = scanQueued;
        this.staleTimeout = staleTimeout == null ? DEFAULT_STALE_TIMEOUT : staleTimeout;
        this.retry = retry;
        this.transactions = transactions;
        this.runs = runs == null ? new ScanRunRegistry() : runs;
    }

    /**
     * Runs a scan_jobs write, retrying SQLite contention with the same bounded backoff as
     * findings. Every attempt opens a fresh transaction, so a rolled-back busy write is never
     * reused and the job is never left half-written; the last busy failure is propagated.
     */
    <T> T writeWithRetry(Supplier<T> attempt) {
        return retry.call(() -> transactions.call(attempt));
    }

    /**
     * Enqueues a scan, superseding the image's previous active scan in the same transaction.
     *
     * <p>The database enforces at most one QUEUED/RUNNING job per image with a partial unique
     * index. When a concurrent re-launch wins that slot first, this call retries once in a
     * fresh transaction so the latest request still ends up with exactly one active scan
     * instead of failing.
     */
    public ScanJob enqueue(UUID imageId, List<String> scanners, String triggeredBy, UUID scheduleId) {
        Enqueued enqueued;
        try {
            enqueued = writeWithRetry(() -> enqueueInTransaction(imageId, scanners, triggeredBy, scheduleId));
        } catch (RuntimeException failure) {
            if (!isActiveScanConflict(failure)) {
                throw failure;
            }
            enqueued = writeWithRetry(() -> enqueueInTransaction(imageId, scanners, triggeredBy, scheduleId));
        }
        for (UUID supersededId : enqueued.superseded()) {
            runs.cancel(supersededId);
        }
        return enqueued.job();
    }

    /** A new job plus the active jobs it superseded, cancelled after the transaction commits. */
    record Enqueued(ScanJob job, List<UUID> superseded) {
    }

    Enqueued enqueueInTransaction(UUID imageId, List<String> scanners, String triggeredBy, UUID scheduleId) {
        if (imageId == null) {
            throw new IllegalArgumentException("Valid imageId is required");
        }
        if (Image.findById(imageId) == null) {
            throw new IllegalArgumentException("Image not found: " + imageId);
        }
        List<String> normalized = normalizeScanners(scanners);
        // Cancel before inserting: the partial unique index allows one active job per image.
        List<UUID> superseded = cancelActiveJobsInTransaction(imageId);
        ScanJob job = new ScanJob();
        job.imageId = imageId;
        job.scheduleId = scheduleId;
        job.scanners = normalized.toArray(String[]::new);
        job.triggeredBy = triggeredBy == null || triggeredBy.isBlank() ? "user" : triggeredBy;
        job.persist();
        if (scanQueued != null) {
            scanQueued.fire(new ScanQueued(job.id));
        }
        return new Enqueued(job, superseded);
    }

    /**
     * Atomically cancels the image's active jobs and drops their incomplete findings. The
     * conditional update makes a job cancelled exactly once, so two concurrent re-launches
     * never cancel each other's new job: each only transitions jobs observed before its insert.
     */
    private List<UUID> cancelActiveJobsInTransaction(UUID imageId) {
        List<ScanJob> active = ScanJob.find(
                        "imageId = ?1 and status in ?2", Sort.by("id"), imageId, ACTIVE_STATUSES)
                .list();
        List<UUID> superseded = new ArrayList<>();
        Instant now = Instant.now();
        for (ScanJob previous : active) {
            int updated = ScanJob.update(
                    "status = ?1, finishedAt = ?2, errorMessage = ?3 where id = ?4 and status in ?5",
                    ScanJob.Status.CANCELLED, now, SUPERSEDED_NOTE, previous.id, ACTIVE_STATUSES);
            if (updated == 1) {
                Finding.delete("scanJobId", previous.id);
                superseded.add(previous.id);
            }
        }
        return superseded;
    }

    /** True when the failure is the single-active-scan unique index on either dialect. */
    static boolean isActiveScanConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null
                    && (message.contains("scan_jobs_one_active_per_image_idx")
                            || message.contains("UNIQUE constraint failed: scan_jobs.image_id"))) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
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
    public long countByStatus(ScanJob.Status status) {
        return ScanJob.count("status", status);
    }

    /** Total jobs matching an optional image filter, so a capped list is never read as complete. */
    @Transactional
    public long countHistory(UUID imageId) {
        return imageId == null ? ScanJob.count() : ScanJob.count("imageId", imageId);
    }

    public List<ScanJob> claimQueued(int limit) {
        return writeWithRetry(() -> claimQueuedInTransaction(limit));
    }

    /**
     * Claims up to {@code limit} queued jobs with a conditional update per row, so two nodes
     * draining at different times can never claim the same job: only the transaction whose
     * update still sees {@code QUEUED} wins it.
     */
    List<ScanJob> claimQueuedInTransaction(int limit) {
        List<ScanJob> candidates = ScanJob.find(
                        "status = ?1", Sort.by("id"),
                        ScanJob.Status.QUEUED)
                .page(0, limit)
                .list();
        if (candidates.isEmpty()) {
            return List.of();
        }
        String workerId = workerIdentity.current();
        Instant now = Instant.now();
        List<ScanJob> claimed = new ArrayList<>();
        for (ScanJob job : candidates) {
            int updated = ScanJob.update(
                    "status = ?1, startedAt = ?2, workerId = ?3 where id = ?4 and status = ?5",
                    ScanJob.Status.RUNNING, now, workerId, job.id, ScanJob.Status.QUEUED);
            if (updated == 1) {
                // The bulk update bypasses this entity; detach before exposing the claimed state
                // so a later flush can never overwrite a concurrent cancel.
                ScanJob.getEntityManager().detach(job);
                job.status = ScanJob.Status.RUNNING;
                job.startedAt = now;
                job.workerId = workerId;
                claimed.add(job);
            }
        }
        return claimed;
    }

    public void finish(UUID jobId, byte[] rawReport, ScanOutcome outcome, List<String> warnings) {
        writeWithRetry(() -> {
            finishInTransaction(jobId, rawReport, outcome, warnings);
            return null;
        });
    }

    /** Values a worker writes when it finishes; null when the job is already CANCELLED. */
    record Finish(ScanJob.Status status, boolean partial, byte[] rawReport, String errorMessage,
            Instant finishedAt) {
    }

    static Finish finishOf(
            ScanJob job, byte[] rawReport, ScanOutcome outcome, List<String> warnings,
            Instant finishedAt) {
        if (job == null || job.status == ScanJob.Status.CANCELLED) {
            // A superseded job is terminal: its worker must never resurrect it.
            return null;
        }
        ScanOutcome resolved = outcome == null ? ScanOutcome.none() : outcome;
        return new Finish(
                resolved.status(),
                resolved.partial(),
                rawReport,
                ScanDiagnostics.join(warnings),
                finishedAt);
    }

    void finishInTransaction(UUID jobId, byte[] rawReport, ScanOutcome outcome, List<String> warnings) {
        Finish finish = finishOf(ScanJob.findById(jobId), rawReport, outcome, warnings, Instant.now());
        if (finish == null) {
            // A superseded job is terminal: drop whatever its worker wrote before noticing.
            Finding.delete("scanJobId", jobId);
            return;
        }
        // Conditional on the status read above: a supersede committed in between stays final.
        int updated = ScanJob.update(
                "status = ?1, partial = ?2, rawReport = ?3, errorMessage = ?4, finishedAt = ?5"
                        + " where id = ?6 and status <> ?7",
                finish.status(), finish.partial(), finish.rawReport(), finish.errorMessage(),
                finish.finishedAt(), jobId, ScanJob.Status.CANCELLED);
        if (updated == 0) {
            Finding.delete("scanJobId", jobId);
        }
    }

    /** Reads a job's status for an owner watching a run that another instance may cancel. */
    public ScanJob.Status statusOf(UUID jobId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            ScanJob job = ScanJob.findById(jobId);
            return job == null ? null : job.status;
        });
    }

    /** Drops the incomplete findings of a cancelled job. */
    public void discardFindings(UUID jobId) {
        writeWithRetry(() -> {
            Finding.delete("scanJobId", jobId);
            return null;
        });
    }

    /**
     * Marks jobs left {@code RUNNING} by a dead owner as failed, plus any RUNNING job that
     * exceeded the stale timeout. A job is recoverable when it has no recorded owner (rows
     * written before the worker_id column), when this node owned it (this node restarted)
     * or when its owner stopped checking in to the cluster.
     *
     * <p>Identity and cluster state are resolved before the transaction opens: on SQLite
     * the datasource allows a single connection, so a nested read transaction would block.
     */
    public int recoverStale() {
        String currentNodeId = workerIdentity.current();
        Set<String> liveNodeIds = workerIdentity.live();
        return QuarkusTransaction.requiringNew()
                .call(() -> markStaleAsFailed(currentNodeId, liveNodeIds, true));
    }

    /**
     * Periodic sweep for the jobs of nodes that stopped checking in while this node kept
     * running, plus any RUNNING job that exceeded the stale timeout. It never touches this
     * node's fresh jobs: a scan dispatched by the local pump may still be executing.
     */
    public int recoverAbandoned() {
        String currentNodeId = workerIdentity.current();
        Set<String> liveNodeIds = workerIdentity.live();
        return QuarkusTransaction.requiringNew()
                .call(() -> markStaleAsFailed(currentNodeId, liveNodeIds, false));
    }

    private int markStaleAsFailed(String currentNodeId, Set<String> liveNodeIds, boolean includeOwnJobs) {
        List<ScanJob> running = ScanJob.find("status", ScanJob.Status.RUNNING).list();
        Instant now = Instant.now();
        Duration timeout = effectiveStaleTimeout();
        List<ScanJob> stale = running.stream()
                .filter(job -> isTimedOut(job, now, timeout)
                        || (includeOwnJobs
                                ? isRecoverable(job.workerId, currentNodeId, liveNodeIds)
                                : isAbandoned(job.workerId, currentNodeId, liveNodeIds)))
                .toList();
        if (stale.isEmpty()) {
            return 0;
        }
        int marked = 0;
        for (ScanJob job : stale) {
            boolean timedOut = isTimedOut(job, now, timeout);
            String note = timedOut
                    ? timedOutNote(timeout)
                    : ScanDiagnostics.sanitize(
                            "interrupted: application restarted before the scan finished");
            // Guarded update: a supersede that committed after the read above stays final.
            marked += ScanJob.update(
                    "status = ?1, errorMessage = ?2, finishedAt = ?3 where id = ?4 and status = ?5",
                    ScanJob.Status.FAILED, note, now, job.id, ScanJob.Status.RUNNING);
        }
        LOG.warnf("Marked %d stale scan job(s) as FAILED", marked);
        return marked;
    }

    /** Effective stale RUNNING timeout; non-positive disables timeout recovery. */
    public Duration staleTimeout() {
        return effectiveStaleTimeout();
    }

    private Duration effectiveStaleTimeout() {
        return staleTimeout == null ? DEFAULT_STALE_TIMEOUT : staleTimeout;
    }

    static boolean isRecoverable(String workerId, String currentNodeId, Set<String> liveNodeIds) {
        if (workerId == null || workerId.isBlank()) {
            return true;
        }
        if (workerId.equals(currentNodeId)) {
            return true;
        }
        return liveNodeIds == null || !liveNodeIds.contains(workerId);
    }

    /** A job is abandoned only when a peer owned it and that peer is no longer alive. */
    static boolean isAbandoned(String workerId, String currentNodeId, Set<String> liveNodeIds) {
        return workerId != null
                && !workerId.isBlank()
                && !workerId.equals(currentNodeId)
                && (liveNodeIds == null || !liveNodeIds.contains(workerId));
    }

    static boolean isTimedOut(ScanJob job, Instant now, Duration timeout) {
        if (job == null || now == null || timeout == null || timeout.isZero() || timeout.isNegative()) {
            return false;
        }
        Instant reference = job.startedAt != null ? job.startedAt : job.createdAt;
        return reference != null && reference.plus(timeout).isBefore(now);
    }

    static String timedOutNote(Duration timeout) {
        return ScanDiagnostics.sanitize("stale: scan job stayed RUNNING for more than "
                + (timeout == null ? "the stale timeout" : timeout));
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
    public Map<UUID, Long> countsByImage() {
        List<Object[]> rows = ScanJob.getEntityManager()
                .createQuery("select j.imageId, count(j) from ScanJob j group by j.imageId", Object[].class)
                .getResultList();
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : rows) {
            UUID imageId = row == null || row.length < 2 ? null : UuidValues.from(row[0]);
            if (imageId != null && row[1] instanceof Number count) {
                counts.put(imageId, count.longValue());
            }
        }
        return counts;
    }

    public List<ScanJob> recent(int limit) {
        return ScanJob.findAll(Sort.by("id").descending())
                .page(0, limit)
                .list();
    }

    public List<ScanJob> historyBySchedule(UUID scheduleId) {
        return ScanJob.find("scheduleId", Sort.by("id").descending(), scheduleId)
                .page(0, 100)
                .list();
    }

    public List<ScanJob> history(UUID imageId) {
        return history(imageId, DEFAULT_HISTORY_LIMIT);
    }

    public List<ScanJob> history(UUID imageId, int limit) {
        return history(imageId, limit, null, null);
    }

    public List<ScanJob> history(UUID imageId, int limit, String sortBy, String sortDir) {
        return historySlice(imageId, historySort(sortBy, sortDir), 0, clampHistoryLimit(limit));
    }

    /**
     * One page of the scan history with the real total from a COUNT, so a page never
     * reports the size of the fetched slice as the whole history.
     */
    @Transactional
    public PageView<ScanJob> historyPage(UUID imageId, Integer page, Integer size, String sortBy, String sortDir) {
        int pageSize = clampHistoryLimit(size == null ? DEFAULT_HISTORY_LIMIT : size);
        long totalItems = countHistory(imageId);
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / pageSize));
        int resolvedPage = Math.min(PageView.normalizePage(page), totalPages);
        List<ScanJob> items = historySlice(imageId, historySort(sortBy, sortDir), resolvedPage - 1, pageSize);
        return new PageView<>(items, totalItems, totalPages, resolvedPage, pageSize);
    }

    private static Sort historySort(String sortBy, String sortDir) {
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
        return Sort.by(field, direction);
    }

    private static List<ScanJob> historySlice(UUID imageId, Sort sort, int pageIndex, int pageSize) {
        if (imageId == null) {
            return ScanJob.findAll(sort).page(pageIndex, pageSize).list();
        }
        return ScanJob.find("imageId", sort, imageId).page(pageIndex, pageSize).list();
    }

    /** Removes all finished (COMPLETED/FAILED/CANCELLED) scan jobs and their findings for an image. */
    @Transactional
    public List<UUID> clearFinishedForImage(UUID imageId) {
        List<ScanJob.Status> finishedStatuses = List.of(
                ScanJob.Status.COMPLETED, ScanJob.Status.FAILED, ScanJob.Status.CANCELLED);
        List<UUID> jobIds = ScanJob.<ScanJob>list("imageId = ?1 and status in ?2", imageId, finishedStatuses)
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
    public Map<UUID, String> imageReferencesFor(List<ScanJob> jobs) {
        Set<UUID> imageIds = jobs.stream()
                .map(job -> job.imageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (imageIds.isEmpty()) {
            return Map.of();
        }
        return Image.<Image>list("id in ?1", imageIds).stream()
                .collect(Collectors.toMap(image -> image.id, image -> image.reference, (a, b) -> a));
    }
}
