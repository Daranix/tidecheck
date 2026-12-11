package io.tidecheck.feature.scanning.adapters.in;

import io.tidecheck.feature.scanning.domain.LogChunk;
import java.util.UUID;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.domain.Image;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.mcp.application.FindingSummary;
import io.tidecheck.feature.mcp.domain.ProgressEvent;
import io.tidecheck.feature.scanning.application.ImageInventory;
import io.tidecheck.feature.scanning.application.ScanHealth;
import io.tidecheck.feature.scanning.application.RawScanReport;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scanning.application.ScanSettingsService;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.ScanLogLevel;
import io.tidecheck.feature.settings.domain.ScanSettingsView;
import io.tidecheck.feature.scanning.application.ScanLogService;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.triage.application.TriageUseCase;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.domain.ScanComparison;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Scan trigger, status, logs and wait tools. */
@ApplicationScoped
public class ScanTools extends AbstractMcpTools {

    static final int DEFAULT_WAIT_TIMEOUT_SECONDS = 120;
    static final int MAX_WAIT_TIMEOUT_SECONDS = 300;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final int MAX_SUMMARY_FINDINGS = 25;
    private static final int HEALTH_RECENT_JOBS = 20;

    @Inject
    ScanJobService jobService;

    @Inject
    ScanLogService logService;

    @Inject
    ScanSettingsService scanSettingsService;

    @Inject
    TriageUseCase triage;

    @Inject
    EntityMapper mapper;

    @Inject
    ObjectMapper json;

    @Tool(name = "trigger_image_scan", description = "Queue vulnerability scans for tracked container image IDs. Waits for completion by default and returns the findings summary.")
    Uni<ToolResponse> triggerImageScan(
            @ToolArg(required = false, description = "Positive tracked image IDs to scan") List<String> imageIds,
            @ToolArg(required = false, description = "Scanners to run (trivy, grype, syft, dockle). Defaults to trivy and grype.") List<String> scanners,
            @ToolArg(required = false, description = "Wait for jobs to finish before returning", defaultValue = "true") boolean waitForCompletion,
            @ToolArg(required = false, description = "Maximum seconds to wait (default 120, max 300)", defaultValue = "120") Integer timeoutSeconds,
            Progress progress,
            McpConnection connection) {
        List<UUID> resolvedImageIds = imageIds == null ? List.of() : imageIds.stream().map(UUID::fromString).toList();
        List<String> resolvedScanners = scanners == null || scanners.isEmpty()
                ? List.of("trivy", "grype")
                : scanners;
        int timeout = clampTimeout(timeoutSeconds == null ? DEFAULT_WAIT_TIMEOUT_SECONDS : timeoutSeconds);
        return offload(() -> execute(
                connection,
                ApiScope.MCP_SCAN,
                progress,
                sink -> trigger(resolvedImageIds, resolvedScanners, waitForCompletion, timeout, connection, sink)));
    }

    @Tool(name = "wait_for_scan", description = "Wait for an existing scan job to finish and return its final status, logs, and vulnerability summary.")
    Uni<ToolResponse> waitForScan(
            @ToolArg(required = false, description = "Scan job ID to wait for") String jobId,
            @ToolArg(required = false, description = "Maximum seconds to wait (default 120, max 300)", defaultValue = "120") Integer timeoutSeconds,
            Progress progress,
            McpConnection connection) {
        UUID parsedJobId = parseUuid(jobId);
        int timeout = clampTimeout(timeoutSeconds == null ? DEFAULT_WAIT_TIMEOUT_SECONDS : timeoutSeconds);
        return offload(() -> execute(
                connection,
                ApiScope.MCP_SCAN,
                progress,
                sink -> waitForJob(parsedJobId, timeout, sink)));
    }

    @Tool(name = "get_scan_status", description = "Get the current status of a scan job or list recent scan jobs for an image.")
    ToolResponse getScanStatus(
            @ToolArg(required = false, description = "Optional scan job ID") String jobId,
            @ToolArg(required = false, description = "Optional image ID filter when jobId is omitted") String imageId,
            @ToolArg(required = false, description = "Max jobs to return when listing (default 10)") Integer limit,
            McpConnection connection) {
        UUID parsedJobId = parseUuid(jobId);
        UUID parsedImageId = parseUuid(imageId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            if (parsedJobId != null) {
                List<JobView> jobs = loadJobViews(List.of(parsedJobId));
                if (jobs.isEmpty()) {
                    throw new IllegalArgumentException("Scan job not found: " + parsedJobId);
                }
                return Map.of("job", jobs.getFirst());
            }
            int resolvedLimit = limit == null ? 10 : Math.max(1, Math.min(100, limit));
            return QuarkusTransaction.requiringNew().call(() -> {
                List<ScanJob> raw = jobService.history(parsedImageId, resolvedLimit, "id", "desc");
                Map<UUID, String> refs = jobService.imageReferencesFor(raw);
                List<JobView> jobs = raw.stream()
                        .map(job -> mapper.toJobView(job, refs.get(job.imageId)))
                        .toList();
                return statusPayload(jobs, jobService.countHistory(parsedImageId));
            });
        });
    }

    @Tool(name = "compare_scans", description = "Compare two scan jobs (jobA baseline, jobB candidate) and classify findings as new, fixed or persistent. Findings match on vulnerability ID, component and installed version when present. Read-only.")
    ToolResponse compareScans(
            @ToolArg(description = "Baseline scan job ID (jobA)") String jobA,
            @ToolArg(description = "Scan job ID compared against the baseline (jobB)") String jobB,
            McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () -> QuarkusTransaction.requiringNew().call(() -> {
            ScanJob baseline = requireJob(jobA, "jobA");
            ScanJob candidate = requireJob(jobB, "jobB");
            Map<UUID, String> refs = jobService.imageReferencesFor(List.of(baseline, candidate));
            List<FindingView> before = triage.search(null, null, null, baseline.id, null, "id", "desc");
            List<FindingView> after = triage.search(null, null, null, candidate.id, null, "id", "desc");
            return comparisonPayload(
                    mapper.toJobView(baseline, refs.get(baseline.imageId)),
                    mapper.toJobView(candidate, refs.get(candidate.imageId)),
                    ScanComparison.of(before, after));
        }));
    }

    @Tool(name = "get_scan_health", description = "Report the scan pipeline health: RUNNING jobs stuck past the stale timeout, FAILED jobs whose findings persistence failed, and scanners that failed in recent jobs. Read-only.")
    ToolResponse getScanHealth(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () -> QuarkusTransaction.requiringNew().call(() -> {
            List<ScanJob> running = ScanJob.list("status", ScanJob.Status.RUNNING);
            List<ScanJob> recent = jobService.recent(HEALTH_RECENT_JOBS);
            List<ScanJob> involved = new ArrayList<>(running);
            involved.addAll(recent);
            Map<UUID, String> refs = jobService.imageReferencesFor(involved);
            Map<UUID, JsonNode> artifacts = new LinkedHashMap<>();
            for (ScanJob job : recent) {
                artifacts.put(job.id, RawScanReport.parse(job.rawReport, json));
            }
            return healthPayload(ScanHealth.of(
                    running, recent, refs, artifacts, Instant.now(), jobService.staleTimeout()));
        }));
    }

    @Tool(name = "get_image_inventory", description = "Read the SBOM package inventory (name, version, type) that syft stored for an image's latest scan. Returns available=false with a reason when no syft inventory exists. Read-only.")
    ToolResponse getImageInventory(
            @ToolArg(description = "Tracked image ID") String imageId,
            McpConnection connection) {
        UUID parsedImageId = requireUuid(imageId, "imageId");
        return execute(connection, ApiScope.MCP_READ, () -> QuarkusTransaction.requiringNew().call(() -> {
            Image image = Image.findById(parsedImageId);
            if (image == null) {
                throw new IllegalArgumentException("Image not found: " + parsedImageId);
            }
            List<ScanJob> jobs = ScanJob
                    .find("imageId", Sort.by("id").descending(), parsedImageId)
                    .list();
            return inventoryPayload(ImageInventory.of(parsedImageId, image.reference, jobs, json));
        }));
    }

    /** Resolves a required job id argument, rejecting blank, malformed and unknown ids clearly. */
    static ScanJob requireJob(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        UUID id;
        try {
            id = UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " is not a valid UUID: " + value);
        }
        ScanJob job = ScanJob.findById(id);
        if (job == null) {
            throw new IllegalArgumentException("Scan job not found: " + id);
        }
        return job;
    }

    static Map<String, Object> statusPayload(List<JobView> jobs, long total) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobs", jobs);
        result.put("total", total);
        result.put("hasMore", total > jobs.size());
        return result;
    }

    static Map<String, Object> comparisonPayload(
            JobView baseline, JobView candidate, ScanComparison comparison) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobA", jobSummary(baseline));
        result.put("jobB", jobSummary(candidate));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("new", comparison.newFindings().size());
        summary.put("fixed", comparison.fixedFindings().size());
        summary.put("persistent", comparison.persistentFindings().size());
        result.put("summary", summary);
        result.put("new", comparison.newFindings());
        result.put("fixed", comparison.fixedFindings());
        result.put("persistent", comparison.persistentFindings());
        return result;
    }

    static Map<String, Object> healthPayload(ScanHealth health) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stuckRunningJobs", health.stuckJobs());
        result.put("persistenceFailures", health.persistenceFailures());
        result.put("failingScanners", health.failingScanners());
        return result;
    }

    static Map<String, Object> inventoryPayload(ImageInventory inventory) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("imageId", inventory.imageId());
        result.put("imageReference", inventory.imageReference());
        result.put("available", inventory.available());
        if (!inventory.available()) {
            result.put("reason", inventory.reason());
        }
        result.put("scanJobId", inventory.scanJobId());
        result.put("scannedAt", inventory.scannedAt());
        result.put("packageCount", inventory.packages().size());
        result.put("packages", inventory.packages());
        return result;
    }

    private static Map<String, Object> jobSummary(JobView job) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("jobId", job.id());
        summary.put("imageId", job.imageId());
        summary.put("imageReference", job.imageReference());
        summary.put("status", job.status());
        summary.put("finishedAt", job.finishedAt());
        return summary;
    }

    @Tool(name = "inspect_scan_logs", description = "Fetch scanner terminal logs and execution status for a scan job or the latest scan of an image. Supports offset reads, a tail of the most recent lines and a minimum level filter (INFO, WARN, ERROR).")
    ToolResponse inspectScanLogs(
            @ToolArg(required = false, description = "Optional scan job ID") String jobId,
            @ToolArg(required = false, description = "Optional image ID (resolves the latest job when jobId is omitted)") String imageId,
            @ToolArg(required = false, description = "Optional byte offset", defaultValue = "0") Integer offset,
            @ToolArg(required = false, description = "Optional number of most recent lines to return; overrides offset") Integer tail,
            @ToolArg(required = false, description = "Optional minimum level filter: INFO, WARN or ERROR") String level,
            McpConnection connection) {
        UUID parsedJobId = parseUuid(jobId);
        UUID parsedImageId = parseUuid(imageId);
        long resolvedOffset = offset == null ? 0L : Math.max(0L, offset);
        return execute(connection, ApiScope.MCP_READ, () -> {
            JobView resolved = QuarkusTransaction.requiringNew().call(() -> {
                ScanJob job = null;
                if (parsedJobId != null) {
                    job = ScanJob.findById(parsedJobId);
                } else {
                    List<ScanJob> recent = jobService.history(parsedImageId, 1, "id", "desc");
                    if (!recent.isEmpty()) {
                        job = recent.getFirst();
                    }
                }
                if (job == null) {
                    return null;
                }
                Map<UUID, String> refs = jobService.imageReferencesFor(List.of(job));
                return mapper.toJobView(job, refs.get(job.imageId));
            });
            if (resolved == null) {
                return Map.of("message", "No matching scan jobs found.");
            }
            LogChunk chunk = logService.read(resolved.id(), resolvedOffset, tail, level);
            ScanLogLevel minimum = ScanLogLevel.parse(level);
            boolean finished = resolved.status() == ScanJob.Status.COMPLETED
                    || resolved.status() == ScanJob.Status.FAILED;
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("jobId", resolved.id());
            result.put("imageId", resolved.imageId());
            result.put("imageReference", resolved.imageReference());
            result.put("scanners", resolved.scanners());
            result.put("status", resolved.status());
            result.put("offset", chunk.offset());
            result.put("content", chunk.content());
            result.put("level", minimum == null ? null : minimum.name());
            result.put("tail", tail);
            result.put("finished", finished);
            return result;
        });
    }

    @Tool(name = "get_scan_settings", description = "Read the effective scan worker concurrency and the pending/running scan queue.")
    ToolResponse getScanSettings(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ,
                () -> scanSettingsResult(scanSettingsService.read()));
    }

    @Tool(name = "update_scan_settings", description = "Change how many scan jobs run in parallel (1-32) without restarting Tidecheck.")
    ToolResponse updateScanSettings(
            @ToolArg(required = false, description = "Max concurrent scan workers (1-32)") Integer maxConcurrentScans,
            McpConnection connection) {
        return execute(connection, ApiScope.MCP_SCAN,
                () -> scanSettingsResult(scanSettingsService.update(
                        maxConcurrentScans, support.actor(connection))));
    }

    private static Map<String, Object> scanSettingsResult(ScanSettingsView view) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("maxConcurrentScans", view.maxConcurrentScans());
        result.put("pendingScans", view.pendingScans());
        result.put("runningScans", view.runningScans());
        return result;
    }

    private Map<String, Object> trigger(
            List<UUID> imageIds,
            List<String> scanners,
            boolean waitForCompletion,
            int timeoutSeconds,
            McpConnection connection,
            Consumer<ProgressEvent> progressSink) {
        if (imageIds.isEmpty()) {
            throw new IllegalArgumentException("At least one positive imageId is required");
        }
        String triggeredBy = support.actor(connection);
        List<JobView> queued = new ArrayList<>();
        for (UUID imageId : imageIds) {
            ScanJob job = jobService.enqueue(imageId, scanners, triggeredBy, null);
            Map<UUID, String> refs = QuarkusTransaction.requiringNew()
                    .call(() -> jobService.imageReferencesFor(List.of(job)));
            queued.add(mapper.toJobView(job, refs.get(job.imageId)));
        }

        List<UUID> jobIds = queued.stream().map(JobView::id).toList();
        progressSink.accept(new ProgressEvent(
                0,
                timeoutSeconds,
                "Queued " + queued.size() + " scan job(s): " + jobIds,
                Map.of("phase", "queued", "jobs", queued)));

        if (!waitForCompletion) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("jobs", queued);
            result.put("completed", false);
            result.put("timedOut", false);
            return result;
        }
        return waitForJobs(jobIds, timeoutSeconds, progressSink);
    }

    private Map<String, Object> waitForJob(
            UUID jobId, int timeoutSeconds, Consumer<ProgressEvent> progressSink) {
        if (jobId == null) {
            throw new IllegalArgumentException("jobId must be a positive integer");
        }
        List<JobView> initial = loadJobViews(List.of(jobId));
        if (initial.isEmpty()) {
            throw new IllegalArgumentException("Scan job not found: " + jobId);
        }
        return waitForJobs(List.of(jobId), timeoutSeconds, progressSink);
    }

    private Map<String, Object> waitForJobs(
            List<UUID> jobIds,
            int timeoutSeconds,
            Consumer<ProgressEvent> progressSink) {
        long deadlineNanos = System.nanoTime() + timeoutSeconds * 1_000_000_000L;
        int elapsedSeconds = 0;
        List<JobView> latestJobs = loadJobViews(jobIds);

        while (!allFinished(latestJobs) && System.nanoTime() < deadlineNanos) {
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            elapsedSeconds++;
            latestJobs = loadJobViews(jobIds);
            List<Map<String, Object>> logsSnapshot = readLogsForJobs(latestJobs);
            progressSink.accept(new ProgressEvent(
                    Math.min(elapsedSeconds, timeoutSeconds),
                    timeoutSeconds,
                    formatProgressMessage(latestJobs),
                    Map.of("phase", "polling", "jobs", latestJobs, "logs", logsSnapshot)));
        }

        boolean completed = allFinished(latestJobs);
        boolean timedOut = !completed;
        List<Map<String, Object>> logs = readLogsForJobs(latestJobs);
        Map<String, Object> findingsSummary = summarizeFindingsForJobs(latestJobs);

        if (completed) {
            progressSink.accept(new ProgressEvent(
                    timeoutSeconds,
                    timeoutSeconds,
                    "Completed " + latestJobs.size() + " scan job(s)",
                    Map.of("phase", "completed", "jobs", latestJobs, "logs", logs, "findingsSummary", findingsSummary)));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobs", latestJobs);
        result.put("completed", completed);
        result.put("timedOut", timedOut);
        result.put("logs", logs);
        result.put("findingsSummary", findingsSummary);
        return result;
    }

    private List<JobView> loadJobViews(List<UUID> jobIds) {
        if (jobIds.isEmpty()) {
            return List.of();
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            List<ScanJob> raw = ScanJob.<ScanJob>list("id in ?1", jobIds);
            Map<UUID, String> refs = jobService.imageReferencesFor(raw);
            Map<UUID, JobView> byId = new LinkedHashMap<>();
            for (ScanJob job : raw) {
                byId.put(job.id, mapper.toJobView(job, refs.get(job.imageId)));
            }
            return jobIds.stream().map(byId::get).filter(Objects::nonNull).toList();
        });
    }

    private List<Map<String, Object>> readLogsForJobs(List<JobView> jobs) {
        List<Map<String, Object>> logs = new ArrayList<>();
        for (JobView job : jobs) {
            LogChunk chunk = logService.readFrom(job.id(), 0L);
            boolean finished = job.status() == ScanJob.Status.COMPLETED
                    || job.status() == ScanJob.Status.FAILED;
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("jobId", job.id());
            entry.put("imageId", job.imageId());
            entry.put("imageReference", job.imageReference());
            entry.put("status", job.status());
            entry.put("offset", chunk.offset());
            entry.put("content", chunk.content());
            entry.put("finished", finished);
            logs.add(entry);
        }
        return logs;
    }

    private Map<String, Object> summarizeFindingsForJobs(List<JobView> jobs) {
        List<FindingView> collected = new ArrayList<>();
        QuarkusTransaction.requiringNew().run(() -> {
            for (JobView job : jobs) {
                collected.addAll(triage.search(null, null, null, job.id(), null, "id", "desc"));
            }
        });
        List<FindingView> sorted = FindingSummary.sortBySeverityThenId(collected);
        List<FindingView> top = sorted.size() > MAX_SUMMARY_FINDINGS
                ? sorted.subList(0, MAX_SUMMARY_FINDINGS)
                : sorted;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", collected.size());
        summary.put("bySeverity", FindingSummary.countBySeverity(collected));
        summary.put("topFindings", top);
        return summary;
    }

    private static boolean allFinished(List<JobView> jobs) {
        return !jobs.isEmpty() && jobs.stream()
                .allMatch(job -> job.status() == ScanJob.Status.COMPLETED
                        || job.status() == ScanJob.Status.FAILED);
    }

    private static String formatProgressMessage(List<JobView> jobs) {
        long running = jobs.stream().filter(job -> job.status() == ScanJob.Status.RUNNING).count();
        long queued = jobs.stream().filter(job -> job.status() == ScanJob.Status.QUEUED).count();
        long done = jobs.size() - running - queued;
        return String.format(
                "Scan progress: %d/%d finished (%d running, %d queued)",
                done, jobs.size(), running, queued);
    }

    private static UUID parseUuid(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    /** Resolves a required UUID argument, rejecting blank and malformed ids clearly. */
    static UUID requireUuid(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " is not a valid UUID: " + value);
        }
    }

    private static int clampTimeout(int seconds) {
        return Math.max(1, Math.min(MAX_WAIT_TIMEOUT_SECONDS, seconds));
    }

    private static Uni<ToolResponse> offload(Supplier<ToolResponse> work) {
        return Uni.createFrom().item(work).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }
}
