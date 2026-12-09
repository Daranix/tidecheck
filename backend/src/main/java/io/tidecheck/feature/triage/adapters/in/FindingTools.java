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

    @Tool(name = "search_findings", description = "Search normalized vulnerability findings across scans by imageId, scanJobId, severity, ignored flag, or keyword.")
    ToolResponse searchFindings(
            @ToolArg(required = false, description = "Filter findings by tracked image ID") String imageId,
            @ToolArg(required = false, description = "Filter findings by specific scan job ID") String scanJobId,
            @ToolArg(required = false, description = "Severity filter (CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN)") String severity,
            @ToolArg(required = false, description = "Ignored filter: true for accepted risks, false for active findings") Boolean ignored,
            @ToolArg(required = false, description = "Substring filter on CVE/vulnerability ID, component, or detail") String q,
            @ToolArg(required = false, description = "Maximum findings to return (default 50, max 200)") Integer limit,
            McpConnection connection) {
        Finding.Severity severityFilter = McpArgs.severity(severity);
        int resolvedLimit = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        UUID parsedImageId = McpArgs.parseUuid(imageId);
        UUID parsedScanJobId = McpArgs.parseUuid(scanJobId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<FindingView> all = QuarkusTransaction.requiringNew().call(
                    () -> triage.search(severityFilter, ignored, parsedImageId, parsedScanJobId, q, "id", "desc"));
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

    @Tool(name = "triage_finding", description = "Mark a vulnerability finding as ignored and/or store a note justifying it.")
    ToolResponse triageFinding(
            @ToolArg(required = false, description = "Finding ID") String findingId,
            @ToolArg(required = false, description = "true marks the finding as an accepted risk, false reactivates it") Boolean ignored,
            @ToolArg(required = false, description = "Optional note, used as the justification when ignoring (max 500 chars)") String note,
            McpConnection connection) {
        if (ignored == null && (note == null || note.isBlank())) {
            throw new IllegalArgumentException("ignored or note is required");
        }
        UUID parsedFindingId = McpArgs.parseUuid(findingId);
        return execute(connection, ApiScope.MCP_TRIAGE, () -> {
            if (parsedFindingId == null) {
                throw new IllegalArgumentException("findingId is required");
            }
            if (!triage.updateTriage(parsedFindingId, ignored, note)) {
                throw new IllegalArgumentException("Finding not found: " + parsedFindingId);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("findingId", parsedFindingId);
            if (ignored != null) {
                result.put("ignored", ignored);
            }
            if (note != null && !note.isBlank()) {
                result.put("note", note);
            }
            result.put("updated", true);
            return result;
        });
    }
}
