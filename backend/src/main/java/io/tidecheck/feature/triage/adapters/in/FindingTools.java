package io.tidecheck.feature.triage.adapters.in;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.application.TriageUseCase;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.mcp.application.FindingSummary;
import io.tidecheck.feature.mcp.application.McpArgs;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Inbound MCP adapter of the triage context. */
@ApplicationScoped
public class FindingTools extends AbstractMcpTools {

    @Inject
    TriageUseCase triage;

    @Tool(name = "search_findings", description = "Search normalized vulnerability findings across scans by imageId, scanJobId, severity, status, or keyword.")
    ToolResponse searchFindings(
            @ToolArg(required = false, description = "Filter findings by tracked image ID") String imageId,
            @ToolArg(required = false, description = "Filter findings by specific scan job ID") String scanJobId,
            @ToolArg(required = false, description = "Severity filter (CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN)") String severity,
            @ToolArg(required = false, description = "Triage status filter (OPEN, TRIAGED, RESOLVED, IGNORED)") String status,
            @ToolArg(required = false, description = "Substring filter on CVE/vulnerability ID, component, or detail") String q,
            @ToolArg(required = false, description = "Maximum findings to return (default 50, max 200)") Integer limit,
            McpConnection connection) {
        Finding.Severity severityFilter = McpArgs.severity(severity);
        Finding.Status statusFilter = McpArgs.status(status);
        int resolvedLimit = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        UUID parsedImageId = McpArgs.parseUuid(imageId);
        UUID parsedScanJobId = McpArgs.parseUuid(scanJobId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<FindingView> all = QuarkusTransaction.requiringNew().call(
                    () -> triage.search(severityFilter, statusFilter, parsedImageId, parsedScanJobId, q, "id", "desc"));
            List<FindingView> sorted = FindingSummary.sortBySeverityThenId(all);
            List<FindingView> items = sorted.size() > resolvedLimit ? sorted.subList(0, resolvedLimit) : sorted;
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("total", all.size());
            result.put("returned", items.size());
            result.put("bySeverity", FindingSummary.countBySeverity(all));
            result.put("findings", items);
            return result;
        });
    }

    @Tool(name = "triage_finding", description = "Update the triage status of a vulnerability finding.")
    ToolResponse triageFinding(
            @ToolArg(required = false, description = "Finding ID") String findingId,
            @ToolArg(required = false, description = "New triage status (OPEN, TRIAGED, RESOLVED, IGNORED)") String status,
            McpConnection connection) {
        Finding.Status parsed = McpArgs.status(status);
        if (parsed == null) {
            throw new IllegalArgumentException("status is required");
        }
        UUID parsedFindingId = McpArgs.parseUuid(findingId);
        return execute(connection, ApiScope.MCP_TRIAGE, () -> {
            if (parsedFindingId == null) {
                throw new IllegalArgumentException("findingId is required");
            }
            if (!triage.setStatus(parsedFindingId, parsed)) {
                throw new IllegalArgumentException("Finding not found: " + parsedFindingId);
            }
            return Map.of("findingId", parsedFindingId, "status", parsed.name(), "updated", true);
        });
    }
}
