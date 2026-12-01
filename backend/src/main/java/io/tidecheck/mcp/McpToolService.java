package io.tidecheck.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.dashboard.DashboardService;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService;
import io.tidecheck.image.ImageService.ImageView;
import io.tidecheck.image.ImageService.RegisterImage;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.registry.ContainerRegistryService;
import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.scan.ScanLogService;
import io.tidecheck.scan.ScheduleService;
import io.tidecheck.scan.ScheduleService.CreateSchedule;
import io.tidecheck.scan.ScheduleService.ScheduleView;
import io.tidecheck.triage.TriageService;
import io.tidecheck.triage.TriageService.FindingView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/**
 * Shared MCP tool registry and execution engine used by both external MCP clients
 * and Tidecheck's in-app AI Chat assistant via {@code /api/mcp}.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class McpToolService {

    static final int DEFAULT_WAIT_TIMEOUT_SECONDS = 120;
    static final int MAX_WAIT_TIMEOUT_SECONDS = 300;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final int MAX_SUMMARY_FINDINGS = 25;

    private final ImageService imageService;
    private final ScanJobService jobService;
    private final ScanLogService logService;
    private final TriageService triageService;
    private final ScheduleService scheduleService;
    private final ContainerRegistryService registryService;
    private final DashboardService dashboardService;
    private final EntityMapper mapper;
    private final ObjectMapper objectMapper;

    public record ProgressEvent(int progress, int total, String message, Map<String, Object> data) {
    }

    public record ToolCallOutcome(boolean isError, Map<String, Object> payload, String textSummary) {
    }

    public ArrayNode listTools() {
        ArrayNode tools = objectMapper.createArrayNode();

        tools.add(toolDef("list_images",
                "List all active tracked container images in Tidecheck.",
                objectSchema(Map.of(), List.of())));

        tools.add(toolDef("register_image",
                "Register a container image reference in Tidecheck before scanning or scheduling.",
                objectSchema(Map.of(
                        "reference", prop("string", "Container image reference (e.g. nginx:latest or ghcr.io/org/app:1.0)"),
                        "architecture", enumProp("string", "CPU architecture", List.of("amd64", "arm64"))
                ), List.of("reference"))));

        tools.add(toolDef("trigger_image_scan",
                "Queue vulnerability scans for one or more tracked container image IDs. "
                        + "By default waitForCompletion=true waits for the scan to finish and returns terminal logs and findings summary.",
                objectSchema(Map.of(
                        "imageIds", arrayProp("integer", "Positive tracked image IDs to scan"),
                        "scanners", arrayProp("string", "Scanners to run (trivy, grype, syft, dockle). Defaults to trivy and grype."),
                        "waitForCompletion", prop("boolean", "Wait for jobs to finish before returning (default true)"),
                        "timeoutSeconds", prop("integer", "Maximum seconds to wait when waitForCompletion is true (default 120, max 300)")
                ), List.of("imageIds"))));

        tools.add(toolDef("wait_for_scan",
                "Wait for an existing scan job to finish and return its final status, logs, and vulnerability summary.",
                objectSchema(Map.of(
                        "jobId", prop("integer", "Scan job ID to wait for"),
                        "timeoutSeconds", prop("integer", "Maximum seconds to wait (default 120, max 300)")
                ), List.of("jobId"))));

        tools.add(toolDef("get_scan_status",
                "Get current status of a specific scan job or list recent scan jobs for an image.",
                objectSchema(Map.of(
                        "jobId", prop("integer", "Optional scan job ID"),
                        "imageId", prop("integer", "Optional image ID filter when jobId is omitted"),
                        "limit", prop("integer", "Max jobs to return when listing (default 10)")
                ), List.of())));

        tools.add(toolDef("inspect_scan_logs",
                "Fetch scanner terminal logs and execution status for a scan job or the latest scan of an image.",
                objectSchema(Map.of(
                        "jobId", prop("integer", "Optional scan job ID"),
                        "imageId", prop("integer", "Optional image ID (resolves latest job when jobId is omitted)"),
                        "offset", prop("integer", "Optional byte offset (default 0)")
                ), List.of())));

        tools.add(toolDef("search_findings",
                "Search normalized vulnerability findings across scans by imageId, scanJobId, severity, status, or keyword.",
                objectSchema(Map.of(
                        "imageId", prop("integer", "Filter findings by tracked image ID"),
                        "scanJobId", prop("integer", "Filter findings by specific scan job ID"),
                        "severity", enumProp("string", "Severity filter", List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO", "UNKNOWN")),
                        "status", enumProp("string", "Triage status filter", List.of("OPEN", "TRIAGED", "RESOLVED", "IGNORED")),
                        "q", prop("string", "Substring filter on CVE/vulnerability ID, component, or detail"),
                        "limit", prop("integer", "Maximum findings to return (default 50, max 200)")
                ), List.of())));

        tools.add(toolDef("triage_finding",
                "Update the triage status of a vulnerability finding.",
                objectSchema(Map.of(
                        "findingId", prop("integer", "Finding ID"),
                        "status", enumProp("string", "New triage status", List.of("OPEN", "TRIAGED", "RESOLVED", "IGNORED"))
                ), List.of("findingId", "status"))));

        tools.add(toolDef("list_schedules",
                "List all configured recurring UTC cron scan schedules.",
                objectSchema(Map.of(), List.of())));

        tools.add(toolDef("create_scan_schedule",
                "Create a recurring 5-field UNIX UTC cron scan schedule for one or more tracked images or all images.",
                objectSchema(Map.of(
                        "name", prop("string", "Unique schedule name (2-120 chars)"),
                        "imageIds", arrayProp("integer", "Target tracked image IDs (ignored if allImages=true)"),
                        "allImages", prop("boolean", "When true, schedules a fleet-wide scan across all active images"),
                        "cron", prop("string", "5-field UNIX UTC cron expression (e.g. '0 3 * * *')"),
                        "cronDescription", prop("string", "Optional human-readable description of the cron cadence"),
                        "scanners", arrayProp("string", "Scanners to run (defaults to trivy and grype)"),
                        "enabled", prop("boolean", "Whether the schedule is active immediately (default true)")
                ), List.of("name", "cron"))));

        tools.add(toolDef("toggle_scan_schedule",
                "Enable or disable an existing recurring scan schedule.",
                objectSchema(Map.of(
                        "scheduleId", prop("integer", "Schedule ID"),
                        "enabled", prop("boolean", "Target enabled state")
                ), List.of("scheduleId", "enabled"))));

        tools.add(toolDef("delete_scan_schedule",
                "Delete an existing recurring scan schedule.",
                objectSchema(Map.of(
                        "scheduleId", prop("integer", "Schedule ID")
                ), List.of("scheduleId"))));

        tools.add(toolDef("list_registries",
                "List configured container registry connections (never exposes stored secrets).",
                objectSchema(Map.of(), List.of())));

        tools.add(toolDef("get_dashboard_summary",
                "Get Tidecheck overview metrics: active images, open/critical findings, severity counts, and recent scan jobs.",
                objectSchema(Map.of(), List.of())));

        return tools;
    }

    public boolean isLongRunningTool(String rawName, JsonNode args) {
        String name = canonicalName(rawName);
        if ("wait_for_scan".equals(name)) {
            return true;
        }
        if ("trigger_image_scan".equals(name)) {
            return args == null || !args.has("waitForCompletion") || args.get("waitForCompletion").asBoolean(true);
        }
        return false;
    }

    public ToolCallOutcome callTool(
            String rawName,
            JsonNode argsNode,
            String actor,
            Consumer<ProgressEvent> progressSink) {
        String name = canonicalName(rawName);
        JsonNode args = argsNode == null || argsNode.isNull() ? objectMapper.createObjectNode() : argsNode;
        Consumer<ProgressEvent> sink = progressSink == null ? ignored -> { } : progressSink;

        try {
            Map<String, Object> result = switch (name) {
                case "list_images" -> listImages();
                case "register_image" -> registerImage(args);
                case "trigger_image_scan" -> triggerImageScan(args, actor, sink);
                case "wait_for_scan" -> waitForScan(args, sink);
                case "get_scan_status" -> getScanStatus(args);
                case "inspect_scan_logs" -> inspectScanLogs(args);
                case "search_findings" -> searchFindings(args);
                case "triage_finding" -> triageFinding(args);
                case "list_schedules" -> listSchedules();
                case "create_scan_schedule" -> createScanSchedule(args);
                case "toggle_scan_schedule" -> toggleScanSchedule(args);
                case "delete_scan_schedule" -> deleteScanSchedule(args);
                case "list_registries" -> listRegistries();
                case "get_dashboard_summary" -> getDashboardSummary();
                default -> throw new IllegalArgumentException("Unknown MCP tool: " + rawName);
            };
            String json = objectMapper.writeValueAsString(result);
            return new ToolCallOutcome(false, result, json);
        } catch (Exception exception) {
            String message = exception.getMessage() == null || exception.getMessage().isBlank()
                    ? exception.getClass().getSimpleName()
                    : exception.getMessage();
            Map<String, Object> err = Map.of("error", message);
            return new ToolCallOutcome(true, err, message);
        }
    }

    static String canonicalName(String rawName) {
        if (rawName == null) {
            return "";
        }
        return switch (rawName.trim()) {
            case "listImages" -> "list_images";
            case "registerImage" -> "register_image";
            case "triggerImageScan" -> "trigger_image_scan";
            case "waitForScan" -> "wait_for_scan";
            case "getScanStatus" -> "get_scan_status";
            case "inspectScanLogs" -> "inspect_scan_logs";
            case "searchFindings" -> "search_findings";
            case "triageFinding" -> "triage_finding";
            case "listSchedules" -> "list_schedules";
            case "createScanSchedule" -> "create_scan_schedule";
            case "toggleScanSchedule" -> "toggle_scan_schedule";
            case "deleteScanSchedule" -> "delete_scan_schedule";
            case "listRegistries" -> "list_registries";
            case "getDashboardSummary" -> "get_dashboard_summary";
            default -> rawName.trim();
        };
    }

    private Map<String, Object> listImages() {
        List<ImageView> images = QuarkusTransaction.requiringNew().call(imageService::list);
        return Map.of("images", images);
    }

    private Map<String, Object> registerImage(JsonNode args) {
        String reference = textArg(args, "reference");
        String architecture = optTextArg(args, "architecture");
        ImageView view = imageService.register(new RegisterImage(reference, architecture));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("image", view);
        map.put("id", view.id());
        map.put("reference", view.reference());
        map.put("architecture", view.architecture());
        map.put("sourceType", view.sourceType());
        map.put("status", view.status());
        return map;
    }

    private Map<String, Object> triggerImageScan(
            JsonNode args, String actor, Consumer<ProgressEvent> progressSink) {
        List<Long> imageIds = longListArg(args, "imageIds");
        if (imageIds.isEmpty()) {
            throw new IllegalArgumentException("At least one positive imageId is required");
        }
        List<String> scanners = stringListArg(args, "scanners");
        if (scanners.isEmpty()) {
            scanners = List.of("trivy", "grype");
        }
        boolean waitForCompletion = !args.has("waitForCompletion") || args.get("waitForCompletion").asBoolean(true);
        int timeoutSeconds = clampTimeout(args.has("timeoutSeconds") ? args.get("timeoutSeconds").asInt(DEFAULT_WAIT_TIMEOUT_SECONDS) : DEFAULT_WAIT_TIMEOUT_SECONDS);

        String triggeredBy = actor == null || actor.isBlank() ? "mcp" : actor;
        List<String> finalScanners = scanners;
        List<JobView> queued = new ArrayList<>();
        for (Long imageId : imageIds) {
            ScanJob job = jobService.enqueue(imageId, finalScanners, triggeredBy, null);
            Map<Long, String> refs = QuarkusTransaction.requiringNew()
                    .call(() -> jobService.imageReferencesFor(List.of(job)));
            queued.add(mapper.toJobView(job, refs.get(job.imageId)));
        }

        List<Long> jobIds = queued.stream().map(JobView::id).toList();
        progressSink.accept(new ProgressEvent(
                0,
                timeoutSeconds,
                "Queued " + queued.size() + " scan job(s): " + jobIds,
                Map.of("phase", "queued", "jobs", queued)));

        if (!waitForCompletion) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("jobs", queued);
            out.put("completed", false);
            out.put("timedOut", false);
            return out;
        }

        return waitForJobsInternal(jobIds, timeoutSeconds, progressSink);
    }

    private Map<String, Object> waitForScan(JsonNode args, Consumer<ProgressEvent> progressSink) {
        long jobId = requiredLongArg(args, "jobId");
        int timeoutSeconds = clampTimeout(
                args.has("timeoutSeconds")
                        ? args.get("timeoutSeconds").asInt(DEFAULT_WAIT_TIMEOUT_SECONDS)
                        : DEFAULT_WAIT_TIMEOUT_SECONDS);
        List<JobView> initial = loadJobViews(List.of(jobId));
        if (initial.isEmpty()) {
            throw new IllegalArgumentException("Scan job not found: " + jobId);
        }
        return waitForJobsInternal(List.of(jobId), timeoutSeconds, progressSink);
    }

    private Map<String, Object> waitForJobsInternal(
            List<Long> jobIds,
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

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobs", latestJobs);
        out.put("completed", completed);
        out.put("timedOut", timedOut);
        out.put("logs", logs);
        out.put("findingsSummary", findingsSummary);
        return out;
    }

    private Map<String, Object> getScanStatus(JsonNode args) {
        if (args.hasNonNull("jobId")) {
            long jobId = args.get("jobId").asLong();
            List<JobView> jobs = loadJobViews(List.of(jobId));
            if (jobs.isEmpty()) {
                throw new IllegalArgumentException("Scan job not found: " + jobId);
            }
            return Map.of("job", jobs.getFirst());
        }
        Long imageId = args.hasNonNull("imageId") ? args.get("imageId").asLong() : null;
        int limit = args.hasNonNull("limit") ? Math.max(1, Math.min(100, args.get("limit").asInt(10))) : 10;
        List<JobView> jobs = QuarkusTransaction.requiringNew().call(() -> {
            List<ScanJob> raw = jobService.history(imageId, limit, "id", "desc");
            Map<Long, String> refs = jobService.imageReferencesFor(raw);
            return raw.stream().map(j -> mapper.toJobView(j, refs.get(j.imageId))).toList();
        });
        return Map.of("jobs", jobs);
    }

    private Map<String, Object> inspectScanLogs(JsonNode args) {
        Long jobId = args.hasNonNull("jobId") ? args.get("jobId").asLong() : null;
        Long imageId = args.hasNonNull("imageId") ? args.get("imageId").asLong() : null;
        long offset = args.hasNonNull("offset") ? Math.max(0L, args.get("offset").asLong(0L)) : 0L;

        JobView resolved = QuarkusTransaction.requiringNew().call(() -> {
            ScanJob job = null;
            if (jobId != null) {
                job = ScanJob.findById(jobId);
            } else {
                List<ScanJob> recent = jobService.history(imageId, 1, "id", "desc");
                if (!recent.isEmpty()) {
                    job = recent.getFirst();
                }
            }
            if (job == null) {
                return null;
            }
            Map<Long, String> refs = jobService.imageReferencesFor(List.of(job));
            return mapper.toJobView(job, refs.get(job.imageId));
        });

        if (resolved == null) {
            return Map.of("message", "No matching scan jobs found.");
        }
        ScanLogService.LogChunk chunk = logService.readFrom(resolved.id(), offset);
        boolean finished = resolved.status() == ScanJob.Status.COMPLETED
                || resolved.status() == ScanJob.Status.FAILED;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobId", resolved.id());
        out.put("imageId", resolved.imageId());
        out.put("imageReference", resolved.imageReference());
        out.put("scanners", resolved.scanners());
        out.put("status", resolved.status());
        out.put("offset", chunk.offset());
        out.put("content", chunk.content());
        out.put("finished", finished);
        return out;
    }

    private Map<String, Object> searchFindings(JsonNode args) {
        Long imageId = args.hasNonNull("imageId") ? args.get("imageId").asLong() : null;
        Long scanJobId = args.hasNonNull("scanJobId") ? args.get("scanJobId").asLong() : null;
        Finding.Severity severity = parseSeverity(optTextArg(args, "severity"));
        Finding.Status status = parseStatus(optTextArg(args, "status"));
        String q = optTextArg(args, "q");
        int limit = args.hasNonNull("limit") ? Math.max(1, Math.min(200, args.get("limit").asInt(50))) : 50;

        List<FindingView> all = QuarkusTransaction.requiringNew().call(
                () -> triageService.search(severity, status, imageId, scanJobId, q, "id", "desc"));
        Map<String, Long> bySeverity = countBySeverity(all);
        List<FindingView> sorted = sortBySeverityThenId(all);
        List<FindingView> items = sorted.size() > limit ? sorted.subList(0, limit) : sorted;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", all.size());
        out.put("returned", items.size());
        out.put("bySeverity", bySeverity);
        out.put("findings", items);
        return out;
    }

    private Map<String, Object> triageFinding(JsonNode args) {
        long findingId = requiredLongArg(args, "findingId");
        String statusRaw = textArg(args, "status");
        Finding.Status status = parseStatus(statusRaw);
        boolean updated = triageService.setStatus(findingId, status);
        if (!updated) {
            throw new IllegalArgumentException("Finding not found: " + findingId);
        }
        return Map.of("findingId", findingId, "status", status.name(), "updated", true);
    }

    private Map<String, Object> listSchedules() {
        List<ScheduleView> schedules = QuarkusTransaction.requiringNew().call(scheduleService::list);
        return Map.of("schedules", schedules);
    }

    private Map<String, Object> createScanSchedule(JsonNode args) {
        String name = textArg(args, "name");
        String cron = textArg(args, "cron");
        boolean allImages = args.has("allImages") && args.get("allImages").asBoolean(false);
        boolean enabled = !args.has("enabled") || args.get("enabled").asBoolean(true);
        List<String> scanners = stringListArg(args, "scanners");
        if (scanners.isEmpty()) {
            scanners = List.of("trivy", "grype");
        }
        List<Long> imageIds = longListArg(args, "imageIds");
        String cronDescription = optTextArg(args, "cronDescription");

        List<ScheduleView> created = new ArrayList<>();
        if (allImages) {
            created.add(scheduleService.create(new CreateSchedule(name, null, cron, scanners, enabled)));
        } else {
            if (imageIds.isEmpty()) {
                throw new IllegalArgumentException("Specify allImages=true or at least one imageId");
            }
            for (Long imageId : imageIds) {
                String scheduleName = imageIds.size() > 1 ? truncate(name + "-" + imageId, 120) : name;
                created.add(scheduleService.create(new CreateSchedule(scheduleName, imageId, cron, scanners, enabled)));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schedules", created);
        if (cronDescription != null) {
            out.put("cronDescription", cronDescription);
        }
        return out;
    }

    private Map<String, Object> toggleScanSchedule(JsonNode args) {
        long scheduleId = requiredLongArg(args, "scheduleId");
        if (!args.has("enabled")) {
            throw new IllegalArgumentException("enabled boolean is required");
        }
        boolean enabled = args.get("enabled").asBoolean();
        ScheduleView updated = QuarkusTransaction.requiringNew().call(() -> {
            var existing = scheduleService.find(scheduleId)
                    .orElseThrow(() -> new IllegalArgumentException("Schedule not found: " + scheduleId));
            return scheduleService.update(scheduleId, new CreateSchedule(
                    existing.name,
                    existing.imageId,
                    existing.cron,
                    List.of(existing.scanners),
                    enabled)).orElseThrow(() -> new IllegalArgumentException("Schedule not found: " + scheduleId));
        });
        return Map.of("schedule", updated, "id", updated.id(), "name", updated.name(), "enabled", updated.enabled());
    }

    private Map<String, Object> deleteScanSchedule(JsonNode args) {
        long scheduleId = requiredLongArg(args, "scheduleId");
        boolean deleted = scheduleService.delete(scheduleId);
        if (!deleted) {
            throw new IllegalArgumentException("Schedule not found: " + scheduleId);
        }
        return Map.of("id", scheduleId, "deleted", true);
    }

    private Map<String, Object> listRegistries() {
        var registries = QuarkusTransaction.requiringNew().call(registryService::list);
        return Map.of("registries", registries);
    }

    private Map<String, Object> getDashboardSummary() {
        var summary = QuarkusTransaction.requiringNew().call(dashboardService::summary);
        return Map.of("summary", summary);
    }

    private List<JobView> loadJobViews(List<Long> jobIds) {
        if (jobIds.isEmpty()) {
            return List.of();
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            List<ScanJob> raw = ScanJob.<ScanJob>list("id in ?1", jobIds);
            Map<Long, String> refs = jobService.imageReferencesFor(raw);
            Map<Long, JobView> byId = new LinkedHashMap<>();
            for (ScanJob job : raw) {
                byId.put(job.id, mapper.toJobView(job, refs.get(job.imageId)));
            }
            return jobIds.stream().map(byId::get).filter(Objects::nonNull).toList();
        });
    }

    private List<Map<String, Object>> readLogsForJobs(List<JobView> jobs) {
        List<Map<String, Object>> logs = new ArrayList<>();
        for (JobView job : jobs) {
            ScanLogService.LogChunk chunk = logService.readFrom(job.id(), 0L);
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
                collected.addAll(triageService.search(null, null, null, job.id(), null, "id", "desc"));
            }
        });
        Map<String, Long> bySeverity = countBySeverity(collected);
        List<FindingView> sorted = sortBySeverityThenId(collected);
        List<FindingView> top = sorted.size() > MAX_SUMMARY_FINDINGS
                ? sorted.subList(0, MAX_SUMMARY_FINDINGS)
                : sorted;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", collected.size());
        summary.put("bySeverity", bySeverity);
        summary.put("topFindings", top);
        return summary;
    }

    private static boolean allFinished(List<JobView> jobs) {
        return !jobs.isEmpty() && jobs.stream()
                .allMatch(job -> job.status() == ScanJob.Status.COMPLETED
                        || job.status() == ScanJob.Status.FAILED);
    }

    private static String formatProgressMessage(List<JobView> jobs) {
        long running = jobs.stream().filter(j -> j.status() == ScanJob.Status.RUNNING).count();
        long queued = jobs.stream().filter(j -> j.status() == ScanJob.Status.QUEUED).count();
        long done = jobs.size() - running - queued;
        return String.format("Scan progress: %d/%d finished (%d running, %d queued)",
                done, jobs.size(), running, queued);
    }

    private static Map<String, Long> countBySeverity(List<FindingView> findings) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Finding.Severity severity : Finding.Severity.values()) {
            long count = findings.stream().filter(f -> f.severity() == severity).count();
            if (count > 0) {
                counts.put(severity.name(), count);
            }
        }
        return counts;
    }

    private static List<FindingView> sortBySeverityThenId(List<FindingView> findings) {
        return findings.stream()
                .sorted(Comparator
                        .comparingInt((FindingView f) -> severityRank(f.severity()))
                        .thenComparing(FindingView::id, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private static int severityRank(Finding.Severity severity) {
        if (severity == null) {
            return 99;
        }
        return switch (severity) {
            case CRITICAL -> 0;
            case HIGH -> 1;
            case MEDIUM -> 2;
            case LOW -> 3;
            case INFO -> 4;
            case UNKNOWN -> 5;
        };
    }

    private static int clampTimeout(int seconds) {
        return Math.max(1, Math.min(MAX_WAIT_TIMEOUT_SECONDS, seconds));
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String textArg(JsonNode args, String key) {
        String value = optTextArg(args, key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    private static String optTextArg(JsonNode args, String key) {
        if (args == null || !args.hasNonNull(key)) {
            return null;
        }
        String text = args.get(key).asText("");
        return text.isBlank() ? null : text.trim();
    }

    private static long requiredLongArg(JsonNode args, String key) {
        if (args == null || !args.hasNonNull(key) || !args.get(key).canConvertToLong()) {
            throw new IllegalArgumentException(key + " must be a positive integer");
        }
        long val = args.get(key).asLong();
        if (val <= 0) {
            throw new IllegalArgumentException(key + " must be a positive integer");
        }
        return val;
    }

    private static List<Long> longListArg(JsonNode args, String key) {
        List<Long> result = new ArrayList<>();
        if (args != null && args.has(key) && args.get(key).isArray()) {
            for (JsonNode item : args.get(key)) {
                if (item.canConvertToLong() && item.asLong() > 0) {
                    result.add(item.asLong());
                }
            }
        }
        return result;
    }

    private static List<String> stringListArg(JsonNode args, String key) {
        List<String> result = new ArrayList<>();
        if (args != null && args.has(key) && args.get(key).isArray()) {
            for (JsonNode item : args.get(key)) {
                String value = item.asText("").trim();
                if (!value.isBlank()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    private static Finding.Severity parseSeverity(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Finding.Severity.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown severity: " + value, exception);
        }
    }

    private static Finding.Status parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Finding.Status.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown status: " + value, exception);
        }
    }

    private ObjectNode toolDef(String name, String description, ObjectNode inputSchema) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("name", name);
        node.put("description", description);
        node.set("inputSchema", inputSchema);
        return node;
    }

    private ObjectNode objectSchema(Map<String, ObjectNode> properties, List<String> required) {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode propsNode = objectMapper.createObjectNode();
        properties.forEach(propsNode::set);
        schema.set("properties", propsNode);
        if (!required.isEmpty()) {
            ArrayNode reqNode = objectMapper.createArrayNode();
            required.forEach(reqNode::add);
            schema.set("required", reqNode);
        }
        return schema;
    }

    private ObjectNode prop(String type, String description) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", type);
        node.put("description", description);
        return node;
    }

    private ObjectNode enumProp(String type, String description, List<String> values) {
        ObjectNode node = prop(type, description);
        ArrayNode enumNode = objectMapper.createArrayNode();
        values.forEach(enumNode::add);
        node.set("enum", enumNode);
        return node;
    }

    private ObjectNode arrayProp(String itemType, String description) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", "array");
        node.put("description", description);
        ObjectNode items = objectMapper.createObjectNode();
        items.put("type", itemType);
        node.set("items", items);
        return node;
    }
}
