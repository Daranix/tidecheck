package io.tidecheck.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirements;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/**
 * Streamable HTTP Model Context Protocol (MCP) server endpoint ({@code /api/mcp}).
 *
 * <p>Authenticated via {@link io.tidecheck.security.SessionFilter} using either the in-app
 * {@code tidecheck_session} cookie or an admin API key ({@code Authorization: Bearer tc_...} or
 * {@code X-API-Key: tc_...}).
 */
@Path("/api/mcp")
@Tag(name = "MCP Server", description = "Model Context Protocol (Streamable HTTP JSON-RPC 2.0) server for internal AI Chat and external AI agents.")
@SecurityRequirements({
    @SecurityRequirement(name = "cookieAuth"),
    @SecurityRequirement(name = "bearerAuth"),
    @SecurityRequirement(name = "apiKeyAuth")
})
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class McpResource {

    private static final String DEFAULT_PROTOCOL_VERSION = "2025-03-26";
    private static final List<String> SUPPORTED_PROTOCOLS = List.of("2025-03-26", "2024-11-05");
    private static final String SERVER_NAME = "tidecheck-mcp";
    private static final String SERVER_VERSION = "0.1.0";

    private final McpToolService toolService;
    private final ObjectMapper objectMapper;

    @POST
    @Blocking
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, MediaType.SERVER_SENT_EVENTS})
    @Operation(
            summary = "Handle MCP JSON-RPC 2.0 request",
            description = "Supports initialize, ping, tools/list, and tools/call. Streams SSE notifications/progress events for long-running scans when Accept includes text/event-stream.")
    @APIResponse(responseCode = "200", description = "JSON-RPC response or SSE stream", content = {
        @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = JsonNode.class)),
        @Content(mediaType = MediaType.SERVER_SENT_EVENTS)
    })
    @APIResponse(responseCode = "202", description = "Notification accepted")
    @APIResponse(responseCode = "400", description = "Invalid JSON-RPC payload")
    @APIResponse(responseCode = "401", description = "Missing or invalid session or API key")
    public Response handlePost(
            InputStream bodyStream,
            @Context HttpHeaders headers,
            @Context SecurityContext securityContext,
            @HeaderParam("Mcp-Session-Id") String sessionId) {
        JsonNode root;
        try {
            root = objectMapper.readTree(bodyStream);
        } catch (IOException exception) {
            return jsonRpcError(null, -32700, "Parse error: invalid JSON");
        }
        if (root == null || root.isNull()) {
            return jsonRpcError(null, -32600, "Invalid Request");
        }

        String effectiveSession = (sessionId == null || sessionId.isBlank())
                ? UUID.randomUUID().toString()
                : sessionId.trim();
        String actor = securityContext != null && securityContext.getUserPrincipal() != null
                ? securityContext.getUserPrincipal().getName()
                : "mcp";
        boolean acceptsSse = acceptsEventStream(headers);

        if (root.isArray()) {
            ArrayNode responses = objectMapper.createArrayNode();
            for (JsonNode item : root) {
                if (item.isObject() && !isNotification(item)) {
                    responses.add(dispatchSingle((ObjectNode) item, actor, effectiveSession));
                }
            }
            if (responses.isEmpty()) {
                return Response.accepted().header("Mcp-Session-Id", effectiveSession).build();
            }
            return Response.ok(responses, MediaType.APPLICATION_JSON_TYPE)
                    .header("Mcp-Session-Id", effectiveSession)
                    .build();
        }

        if (!root.isObject()) {
            return jsonRpcError(null, -32600, "Invalid Request");
        }

        ObjectNode request = (ObjectNode) root;
        if (isNotification(request)) {
            return Response.accepted().header("Mcp-Session-Id", effectiveSession).build();
        }

        String method = request.path("method").asText("");
        if ("tools/call".equals(method)) {
            JsonNode params = request.path("params");
            String toolName = params.path("name").asText("");
            JsonNode toolArgs = params.get("arguments");
            if (acceptsSse && toolService.isLongRunningTool(toolName, toolArgs)) {
                return streamToolCall(request, toolName, toolArgs, actor, effectiveSession);
            }
        }

        ObjectNode responsePayload = dispatchSingle(request, actor, effectiveSession);
        return Response.ok(responsePayload, MediaType.APPLICATION_JSON_TYPE)
                .header("Mcp-Session-Id", effectiveSession)
                .build();
    }

    @GET
    @Produces({MediaType.APPLICATION_JSON, MediaType.SERVER_SENT_EVENTS})
    @Operation(
            summary = "Probe or open MCP Streamable HTTP endpoint",
            description = "Returns server capabilities metadata as JSON or an initial SSE endpoint event when text/event-stream is requested.")
    @APIResponse(responseCode = "200", description = "MCP server metadata or SSE stream", content = {
        @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Map.class)),
        @Content(mediaType = MediaType.SERVER_SENT_EVENTS)
    })
    public Response handleGet(@Context HttpHeaders headers) {
        if (acceptsEventStream(headers)) {
            StreamingOutput output = out -> {
                out.write(": connected to tidecheck-mcp\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            };
            return Response.ok(output, MediaType.SERVER_SENT_EVENTS)
                    .header("Cache-Control", "no-cache")
                    .build();
        }
        return Response.ok(Map.of(
                "name", SERVER_NAME,
                "version", SERVER_VERSION,
                "protocolVersion", DEFAULT_PROTOCOL_VERSION,
                "transport", "streamable-http"))
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @DELETE
    @Operation(summary = "Close MCP session", description = "Terminates a Streamable HTTP MCP session.")
    @APIResponse(responseCode = "204", description = "Session closed")
    public Response handleDelete() {
        return Response.noContent().build();
    }

    private Response streamToolCall(
            ObjectNode request,
            String toolName,
            JsonNode toolArgs,
            String actor,
            String sessionId) {
        JsonNode idNode = request.get("id");
        JsonNode progressToken = request.path("params").path("_meta").get("progressToken");

        StreamingOutput stream = out -> {
            McpToolService.ToolCallOutcome outcome = toolService.callTool(toolName, toolArgs, actor, event -> {
                try {
                    writeSseNotification(out, progressToken, event);
                } catch (IOException ignored) {
                    // Client disconnected; let tool execution finish cleanly.
                }
            });
            ObjectNode resultNode = toToolCallResult(outcome);
            ObjectNode envelope = jsonRpcSuccess(idNode, resultNode);
            writeSseMessage(out, envelope);
        };

        return Response.ok(stream, MediaType.SERVER_SENT_EVENTS)
                .header("Mcp-Session-Id", sessionId)
                .header("Cache-Control", "no-cache")
                .header("Connection", "keep-alive")
                .header("X-Accel-Buffering", "no")
                .build();
    }

    private void writeSseNotification(
            OutputStream out, JsonNode progressToken, McpToolService.ProgressEvent event) throws IOException {
        ObjectNode notification = objectMapper.createObjectNode();
        notification.put("jsonrpc", "2.0");
        notification.put("method", "notifications/progress");
        ObjectNode params = objectMapper.createObjectNode();
        if (progressToken != null && !progressToken.isNull()) {
            params.set("progressToken", progressToken);
        } else {
            params.put("progressToken", "tidecheck-scan");
        }
        params.put("progress", event.progress());
        params.put("total", event.total());
        params.put("message", event.message());
        if (event.data() != null && !event.data().isEmpty()) {
            params.set("data", objectMapper.valueToTree(event.data()));
        }
        notification.set("params", params);
        writeSseMessage(out, notification);
    }

    private void writeSseMessage(OutputStream out, ObjectNode payload) throws IOException {
        String frame = "event: message\ndata: " + objectMapper.writeValueAsString(payload) + "\n\n";
        out.write(frame.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private ObjectNode dispatchSingle(ObjectNode request, String actor, String sessionId) {
        JsonNode idNode = request.get("id");
        String method = request.path("method").asText("");
        return switch (method) {
            case "initialize" -> jsonRpcSuccess(idNode, buildInitializeResult(request.path("params")));
            case "ping" -> jsonRpcSuccess(idNode, objectMapper.createObjectNode());
            case "tools/list" -> {
                ObjectNode res = objectMapper.createObjectNode();
                res.set("tools", toolService.listTools());
                yield jsonRpcSuccess(idNode, res);
            }
            case "tools/call" -> {
                JsonNode params = request.path("params");
                String toolName = params.path("name").asText("");
                if (toolName.isBlank()) {
                    yield jsonRpcErrorNode(idNode, -32602, "Tool name is required");
                }
                McpToolService.ToolCallOutcome outcome = toolService.callTool(
                        toolName, params.get("arguments"), actor, ignored -> { });
                yield jsonRpcSuccess(idNode, toToolCallResult(outcome));
            }
            default -> jsonRpcErrorNode(idNode, -32601, "Method not found: " + method);
        };
    }

    private ObjectNode buildInitializeResult(JsonNode params) {
        String clientVersion = params != null ? params.path("protocolVersion").asText("") : "";
        String negotiatedVersion = SUPPORTED_PROTOCOLS.contains(clientVersion)
                ? clientVersion
                : DEFAULT_PROTOCOL_VERSION;

        ObjectNode result = objectMapper.createObjectNode();
        result.put("protocolVersion", negotiatedVersion);

        ObjectNode capabilities = objectMapper.createObjectNode();
        ObjectNode toolsCap = objectMapper.createObjectNode();
        toolsCap.put("listChanged", false);
        capabilities.set("tools", toolsCap);
        result.set("capabilities", capabilities);

        ObjectNode serverInfo = objectMapper.createObjectNode();
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", SERVER_VERSION);
        result.set("serverInfo", serverInfo);
        result.put("instructions",
                "Tidecheck MCP server for container vulnerability scanning, finding triage, and UTC cron scheduling. "
                        + "trigger_image_scan waits for scan completion by default and returns findingsSummary.");
        return result;
    }

    private ObjectNode toToolCallResult(McpToolService.ToolCallOutcome outcome) {
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode content = objectMapper.createArrayNode();
        ObjectNode textPart = objectMapper.createObjectNode();
        textPart.put("type", "text");
        textPart.put("text", outcome.textSummary());
        content.add(textPart);
        result.set("content", content);
        result.set("structuredContent", objectMapper.valueToTree(outcome.payload()));
        result.put("isError", outcome.isError());
        return result;
    }

    private ObjectNode jsonRpcSuccess(JsonNode idNode, JsonNode resultNode) {
        ObjectNode response = objectMapper.createObjectNode();
        response.put("jsonrpc", "2.0");
        if (idNode != null) {
            response.set("id", idNode);
        } else {
            response.putNull("id");
        }
        response.set("result", resultNode);
        return response;
    }

    private ObjectNode jsonRpcErrorNode(JsonNode idNode, int code, String message) {
        ObjectNode response = objectMapper.createObjectNode();
        response.put("jsonrpc", "2.0");
        if (idNode != null) {
            response.set("id", idNode);
        } else {
            response.putNull("id");
        }
        ObjectNode error = objectMapper.createObjectNode();
        error.put("code", code);
        error.put("message", message);
        response.set("error", error);
        return response;
    }

    private Response jsonRpcError(JsonNode idNode, int code, String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(jsonRpcErrorNode(idNode, code, message))
                .build();
    }

    private static boolean isNotification(JsonNode node) {
        return !node.has("id") || node.get("id").isNull();
    }

    private static boolean acceptsEventStream(HttpHeaders headers) {
        if (headers == null) {
            return false;
        }
        List<String> acceptValues = headers.getRequestHeader(HttpHeaders.ACCEPT);
        if (acceptValues == null) {
            return false;
        }
        for (String header : acceptValues) {
            if (header != null && header.toLowerCase().contains(MediaType.SERVER_SENT_EVENTS)) {
                return true;
            }
        }
        return false;
    }
}
