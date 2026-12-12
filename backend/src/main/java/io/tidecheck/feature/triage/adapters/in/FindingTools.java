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
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingExport;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingQuery;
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
import java.util.Set;

/** Inbound MCP adapter of the triage context. */
@ApplicationScoped
public class FindingTools extends AbstractMcpTools {

    @Inject
    TriageUseCase triage;

    @Tool(name = "search_findings", description = "Search normalized vulnerability findings across scans by imageId, scanJobId, severity (single or multiple), ignored flag, exact vulnId, hasFix, keyword, or created-at range. Results are ordered by severity then id and paged with offset/limit; the response keeps the declared total of the filtered set.")
    ToolResponse searchFindings(
            @ToolArg(required = false, description = "Filter findings by tracked image ID") String imageId,
            @ToolArg(required = false, description = "Filter findings by specific scan job ID") String scanJobId,
            @ToolArg(required = false, description = "Single severity filter (CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN)") String severity,
            @ToolArg(required = false, description = "Comma-separated severity filter, combined with severity (e.g. HIGH,CRITICAL)") String severities,
            @ToolArg(required = false, description = "Ignored filter: true for accepted risks, false for active findings") Boolean ignored,
            @ToolArg(required = false, description = "Substring filter on CVE/vulnerability ID, component, or detail") String q,
            @ToolArg(required = false, description = "Exact vulnerability ID filter (case-insensitive, e.g. CVE-2024-1234)") String vulnId,
            @ToolArg(required = false, description = "Fixed-version filter: true for findings with a known fix, false for findings without one") Boolean hasFix,
            @ToolArg(required = false, description = "Only findings created at or after this ISO-8601 instant (e.g. 2026-01-01T00:00:00Z)") String createdAfter,
            @ToolArg(required = false, description = "Only findings created at or before this ISO-8601 instant (e.g. 2026-01-31T23:59:59Z)") String createdBefore,
            @ToolArg(required = false, description = "Number of findings to skip for pagination (default 0)") Integer offset,
            @ToolArg(required = false, description = "Maximum findings to return (default 50, max 200)") Integer limit,
            McpConnection connection) {
        Set<Finding.Severity> severityFilter = McpArgs.severities(severity, severities);
        Finding.Severity databaseSeverity = severityFilter.size() == 1
                ? severityFilter.iterator().next()
                : null;
        int resolvedOffset = offset == null ? 0 : Math.max(0, offset);
        int resolvedLimit = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        FindingQuery query = new FindingQuery(
                severityFilter,
                vulnId,
                McpArgs.instant("createdAfter", createdAfter),
                McpArgs.instant("createdBefore", createdBefore),
                hasFix);
        UUID parsedImageId = McpArgs.parseUuid(imageId);
        UUID parsedScanJobId = McpArgs.parseUuid(scanJobId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<FindingView> all = QuarkusTransaction.requiringNew().call(
                    () -> triage.search(databaseSeverity, ignored, parsedImageId, parsedScanJobId, q, "id", "desc"));
            return summarize(all, query, resolvedOffset, resolvedLimit);
        });
    }

    /** Applies the in-memory filters, orders by severity then id and pages the result set. */
    static Map<String, Object> summarize(
            List<FindingView> all, FindingQuery query, int offset, int limit) {
        List<FindingView> filtered = query.apply(all);
        List<FindingView> sorted = FindingSummary.sortBySeverityThenId(filtered);
        FindingPage page = FindingPage.of(sorted, offset, limit);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", filtered.size());
        result.put("returned", page.items().size());
        result.put("offset", offset);
        result.put("limit", limit);
        result.put("bySeverity", FindingSummary.countBySeverity(filtered));
        result.put("findings", page.items());
        return result;
    }

    @Tool(name = "get_finding_detail", description = "Get one vulnerability finding by ID with its scanner detail and every scanner's advisory text for the same vulnerability. Enrichment fields (CVSS, EPSS, KEV, fixed version) appear only when a source provides them.")
    ToolResponse getFindingDetail(
            @ToolArg(description = "Finding ID") String findingId,
            McpConnection connection) {
        UUID parsedFindingId = McpArgs.parseUuid(findingId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            if (parsedFindingId == null) {
                throw new IllegalArgumentException("findingId is required");
            }
            FindingDetail detail = triage.findDetail(parsedFindingId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Finding not found: " + parsedFindingId));
            return detail(detail);
        });
    }

    /** Maps one detail to its MCP payload, omitting enrichment that has no source. */
    static Map<String, Object> detail(FindingDetail detail) {
        FindingView view = detail.finding();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("findingId", view.id());
        result.put("scanJobId", view.scanJobId());
        result.put("scanner", view.scanner());
        result.put("vulnId", view.vulnId());
        result.put("severity", view.severity());
        result.put("component", view.component());
        result.put("sources", view.sources());
        result.put("ignored", view.ignored());
        result.put("createdAt", view.createdAt());
        putIfPresent(result, "version", view.version());
        putIfPresent(result, "detail", view.detail());
        putIfPresent(result, "note", view.note());
        putIfPresent(result, "cvss", detail.cvss());
        putIfPresent(result, "epss", detail.epss());
        putIfPresent(result, "kev", detail.kev());
        putIfPresent(result, "fixedVersion", detail.fixedVersion());
        return result;
    }

    private static void putIfPresent(Map<String, Object> result, String key, Object value) {
        if (value != null) {
            result.put(key, value);
        }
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

    @Tool(name = "export_findings", description = "Export the current filtered findings as one document: json (array of findings), csv, sarif (2.1.0) or cyclonedx (1.5 JSON BOM). Accepts the same filters as search_findings except pagination; read-only.")
    ToolResponse exportFindings(
            @ToolArg(required = false, description = "Filter findings by tracked image ID") String imageId,
            @ToolArg(required = false, description = "Filter findings by specific scan job ID") String scanJobId,
            @ToolArg(required = false, description = "Single severity filter (CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN)") String severity,
            @ToolArg(required = false, description = "Comma-separated severity filter, combined with severity (e.g. HIGH,CRITICAL)") String severities,
            @ToolArg(required = false, description = "Ignored filter: true for accepted risks, false for active findings") Boolean ignored,
            @ToolArg(required = false, description = "Substring filter on CVE/vulnerability ID, component, or detail") String q,
            @ToolArg(required = false, description = "Exact vulnerability ID filter (case-insensitive, e.g. CVE-2024-1234)") String vulnId,
            @ToolArg(required = false, description = "Fixed-version filter: true for findings with a known fix, false for findings without one") Boolean hasFix,
            @ToolArg(required = false, description = "Only findings created at or after this ISO-8601 instant") String createdAfter,
            @ToolArg(required = false, description = "Only findings created at or before this ISO-8601 instant") String createdBefore,
            @ToolArg(description = "Export format: json, csv, sarif or cyclonedx") String format,
            McpConnection connection) {
        FindingExport.Format parsedFormat = FindingExport.parse(format);
        Set<Finding.Severity> severityFilter = McpArgs.severities(severity, severities);
        Finding.Severity databaseSeverity = severityFilter.size() == 1
                ? severityFilter.iterator().next()
                : null;
        FindingQuery query = new FindingQuery(
                severityFilter,
                vulnId,
                McpArgs.instant("createdAfter", createdAfter),
                McpArgs.instant("createdBefore", createdBefore),
                hasFix);
        UUID parsedImageId = McpArgs.parseUuid(imageId);
        UUID parsedScanJobId = McpArgs.parseUuid(scanJobId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<FindingView> all = QuarkusTransaction.requiringNew().call(
                    () -> triage.search(
                            databaseSeverity, ignored, parsedImageId, parsedScanJobId, q, "id", "desc"));
            return exportPayload(parsedFormat, query.apply(all));
        });
    }

    /** Renders the filtered findings and flattens the document into the MCP payload. */
    static Map<String, Object> exportPayload(
            FindingExport.Format format, List<FindingView> findings) {
        FindingExport.Document document = FindingExport.render(format, findings);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("format", format.id());
        result.put("mediaType", document.mediaType());
        result.put("total", document.total());
        result.put("document", document.content());
        return result;
    }

    @Tool(name = "list_ignored", description = "List the findings currently marked as ignored (accepted risk) with their note, optionally filtered by keyword and paged. Read-only.")
    ToolResponse listIgnored(
            @ToolArg(required = false, description = "Substring filter on CVE/vulnerability ID, component, or detail") String q,
            @ToolArg(required = false, description = "Number of ignored findings to skip (default 0)") Integer offset,
            @ToolArg(required = false, description = "Maximum ignored findings to return (default 50, max 200)") Integer limit,
            McpConnection connection) {
        int resolvedOffset = offset == null ? 0 : Math.max(0, offset);
        int resolvedLimit = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<FindingView> all = QuarkusTransaction.requiringNew().call(
                    () -> triage.search(null, true, null, null, q, "id", "desc"));
            return summarize(all, FindingQuery.none(), resolvedOffset, resolvedLimit);
        });
    }

    @Tool(name = "get_triage_history", description = "Get one finding's triage state. Tidecheck persists only the current ignored flag and note, so transitions and prior notes are returned empty with historyAvailable=false and the reason; read-only.")
    ToolResponse getTriageHistory(
            @ToolArg(description = "Finding ID") String findingId,
            McpConnection connection) {
        UUID parsedFindingId = McpArgs.parseUuid(findingId);
        return execute(connection, ApiScope.MCP_READ, () -> {
            if (parsedFindingId == null) {
                throw new IllegalArgumentException("findingId is required");
            }
            FindingView view = triage.findDetail(parsedFindingId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Finding not found: " + parsedFindingId))
                    .finding();
            return triageHistory(view);
        });
    }

    /** Current triage state plus the explicit gap: no triage event history is persisted. */
    static Map<String, Object> triageHistory(FindingView view) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("findingId", view.id());
        result.put("ignored", view.ignored());
        putIfPresent(result, "note", view.note());
        result.put("historyAvailable", false);
        result.put("transitions", List.of());
        result.put("notes", List.of());
        result.put("reason",
                "No triage history is persisted: findings store only the current ignored flag and note.");
        return result;
    }
}
