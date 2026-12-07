package io.tidecheck.feature.scheduling.adapters.in;

import java.util.UUID;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.domain.Schedule;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.mcp.application.McpArgs;
import io.tidecheck.feature.scheduling.application.ScheduleService;
import io.tidecheck.feature.scheduling.application.ScheduleService.CreateSchedule;
import io.tidecheck.feature.scheduling.application.ScheduleService.ScheduleView;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Recurring scan schedule tools. */
@ApplicationScoped
public class ScheduleTools extends AbstractMcpTools {

    @Inject
    ScheduleService scheduleService;

    @Tool(name = "list_schedules", description = "List all configured recurring UTC cron scan schedules.")
    ToolResponse listSchedules(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () ->
                Map.of("schedules", QuarkusTransaction.requiringNew().call(scheduleService::list)));
    }

    @Tool(name = "create_scan_schedule", description = "Create a recurring 5-field UNIX UTC cron scan schedule for tracked images or all images.")
    ToolResponse createScanSchedule(
            @ToolArg(required = false, description = "Unique schedule name (2-120 chars)") String name,
            @ToolArg(required = false, description = "Target tracked image IDs (ignored if allImages=true)") List<String> imageIds,
            @ToolArg(required = false, description = "When true, schedules a fleet-wide scan across all active images") Boolean allImages,
            @ToolArg(required = false, description = "5-field UNIX UTC cron expression (e.g. '0 3 * * *')") String cron,
            @ToolArg(required = false, description = "Optional human-readable description of the cron cadence") String cronDescription,
            @ToolArg(required = false, description = "Scanners to run (defaults to trivy and grype)") List<String> scanners,
            @ToolArg(required = false, description = "Whether the schedule is active immediately", defaultValue = "true") Boolean enabled,
            McpConnection connection) {
        List<String> resolvedScanners = scanners == null || scanners.isEmpty()
                ? List.of("trivy", "grype")
                : scanners;
        List<UUID> resolvedImageIds = imageIds == null ? List.of() : imageIds.stream().map(UUID::fromString).toList();
        boolean resolvedEnabled = enabled == null || enabled;
        boolean fleetWide = Boolean.TRUE.equals(allImages);
        return execute(connection, ApiScope.MCP_SCHEDULE, () -> {
            List<ScheduleView> created = new ArrayList<>();
            if (fleetWide) {
                created.add(scheduleService.create(new CreateSchedule(name, null, cron, resolvedScanners, resolvedEnabled)));
            } else {
                if (resolvedImageIds.isEmpty()) {
                    throw new IllegalArgumentException("Specify allImages=true or at least one imageId");
                }
                for (UUID imageId : resolvedImageIds) {
                    String scheduleName = resolvedImageIds.size() > 1
                            ? McpArgs.truncate(name + "-" + imageId, 120)
                            : name;
                    created.add(scheduleService.create(
                            new CreateSchedule(scheduleName, imageId, cron, resolvedScanners, resolvedEnabled)));
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("schedules", created);
            if (cronDescription != null) {
                result.put("cronDescription", cronDescription);
            }
            return result;
        });
    }

    @Tool(name = "toggle_scan_schedule", description = "Enable or disable an existing recurring scan schedule.")
    ToolResponse toggleScanSchedule(
            @ToolArg(required = false, description = "Schedule ID") String scheduleId,
            @ToolArg(required = false, description = "Target enabled state") Boolean enabled,
            McpConnection connection) {
        UUID parsedScheduleId = McpArgs.parseUuid(scheduleId);
        if (parsedScheduleId == null) {
            throw new IllegalArgumentException("scheduleId is required");
        }
        if (enabled == null) {
            throw new IllegalArgumentException("enabled boolean is required");
        }
        return execute(connection, ApiScope.MCP_SCHEDULE, () -> {
            ScheduleView updated = QuarkusTransaction.requiringNew().call(() -> {
                Schedule existing = scheduleService.find(parsedScheduleId)
                        .orElseThrow(() -> new IllegalArgumentException("Schedule not found: " + parsedScheduleId));
                return scheduleService.update(parsedScheduleId, new CreateSchedule(
                        existing.name,
                        existing.imageId,
                        existing.cron,
                        List.of(existing.scanners),
                        enabled)).orElseThrow(() -> new IllegalArgumentException("Schedule not found: " + parsedScheduleId));
            });
            return Map.of(
                    "schedule", updated,
                    "id", updated.id(),
                    "name", updated.name(),
                    "enabled", updated.enabled());
        });
    }

    @Tool(name = "delete_scan_schedule", description = "Delete an existing recurring scan schedule.")
    ToolResponse deleteScanSchedule(
            @ToolArg(required = false, description = "Schedule ID") String scheduleId, McpConnection connection) {
        UUID parsedScheduleId = McpArgs.parseUuid(scheduleId);
        if (parsedScheduleId == null) {
            throw new IllegalArgumentException("scheduleId is required");
        }
        return execute(connection, ApiScope.MCP_SCHEDULE, () -> {
            if (!scheduleService.delete(parsedScheduleId)) {
                throw new IllegalArgumentException("Schedule not found: " + parsedScheduleId);
            }
            return Map.of("id", parsedScheduleId, "deleted", true);
        });
    }
}
