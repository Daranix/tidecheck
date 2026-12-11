package io.tidecheck.feature.dashboard.adapters.in;

import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.feature.dashboard.application.DashboardService;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;

/** Inbound MCP adapter of the dashboard context. */
@ApplicationScoped
public class DashboardTools extends AbstractMcpTools {

    @Inject
    DashboardService dashboardService;

    @Tool(name = "get_dashboard_summary", description = "Get Tidecheck overview metrics: active images, findings, severity counts, and recent scan jobs. "
            + "`openFindings` is the raw finding row total (the same vulnerability repeats across scans); "
            + "`currentFindings` is the distinct current count (latest completed scan per image, deduplicated by image + vulnId + component).")
    ToolResponse getDashboardSummary(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () ->
                Map.of("summary", QuarkusTransaction.requiringNew().call(dashboardService::summary)));
    }
}
