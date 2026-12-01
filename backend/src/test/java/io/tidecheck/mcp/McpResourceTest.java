package io.tidecheck.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.tidecheck.dashboard.DashboardService;
import io.tidecheck.image.ImageService;
import io.tidecheck.mapper.EntityMapperImpl;
import io.tidecheck.registry.ContainerRegistryService;
import io.tidecheck.scan.ScanJobService;
import io.tidecheck.scan.ScanLogService;
import io.tidecheck.scan.ScheduleService;
import io.tidecheck.triage.TriageService;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class McpResourceTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private McpToolService toolService;
    private McpResource resource;

    @BeforeEach
    void setUp() {
        toolService = mock(McpToolService.class);
        resource = new McpResource(toolService, mapper);
    }

    @Test
    void initializeAndNotificationAndMethodErrorsFollowJsonRpcContract() throws Exception {
        String initPayload = """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}
                """;
        Response initResp = resource.handlePost(
                bytes(initPayload), headers(MediaType.APPLICATION_JSON), security("admin"), null);
        assertEquals(200, initResp.getStatus());
        assertNotNull(initResp.getHeaderString("Mcp-Session-Id"));
        JsonNode body = (JsonNode) initResp.getEntity();
        assertEquals("2025-03-26", body.path("result").path("protocolVersion").asText());
        assertEquals("tidecheck-mcp", body.path("result").path("serverInfo").path("name").asText());

        String notifyPayload = """
                {"jsonrpc":"2.0","method":"notifications/initialized"}
                """;
        Response notifyResp = resource.handlePost(
                bytes(notifyPayload), headers(MediaType.APPLICATION_JSON), security("admin"), "sess-1");
        assertEquals(202, notifyResp.getStatus());

        String unknownPayload = """
                {"jsonrpc":"2.0","id":2,"method":"unknown/op"}
                """;
        Response unknownResp = resource.handlePost(
                bytes(unknownPayload), headers(MediaType.APPLICATION_JSON), security("admin"), "sess-1");
        assertEquals(200, unknownResp.getStatus());
        JsonNode errBody = (JsonNode) unknownResp.getEntity();
        assertEquals(-32601, errBody.path("error").path("code").asInt());
    }

    @Test
    void toolsListExposesUnifiedToolsetAndRealMcpToolServiceListsAllFourteenTools() {
        McpToolService realService = new McpToolService(
                mock(ImageService.class),
                mock(ScanJobService.class),
                mock(ScanLogService.class),
                mock(TriageService.class),
                mock(ScheduleService.class),
                mock(ContainerRegistryService.class),
                mock(DashboardService.class),
                new EntityMapperImpl(),
                mapper);

        ArrayNode tools = realService.listTools();
        assertEquals(14, tools.size());
        assertTrue(realService.isLongRunningTool("trigger_image_scan", mapper.createObjectNode()));
        assertTrue(realService.isLongRunningTool("wait_for_scan", mapper.createObjectNode()));
        assertFalse(realService.isLongRunningTool("list_images", mapper.createObjectNode()));
        assertEquals("trigger_image_scan", McpToolService.canonicalName("triggerImageScan"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void longRunningToolStreamsProgressAndFinalJsonRpcResultWhenAcceptingSse() throws Exception {
        when(toolService.isLongRunningTool(eq("trigger_image_scan"), any())).thenReturn(true);
        when(toolService.callTool(eq("trigger_image_scan"), any(), eq("admin"), any()))
                .thenAnswer(inv -> {
                    Consumer<McpToolService.ProgressEvent> sink = inv.getArgument(3);
                    sink.accept(new McpToolService.ProgressEvent(
                            1, 10, "Scan progress: 0/1 finished", Map.of("phase", "polling")));
                    Map<String, Object> result = Map.of("completed", true, "jobs", List.of(Map.of("id", 5)));
                    return new McpToolService.ToolCallOutcome(
                            false, result, mapper.writeValueAsString(result));
                });

        String callPayload = """
                {
                  "jsonrpc": "2.0",
                  "id": "req-1",
                  "method": "tools/call",
                  "params": {
                    "name": "trigger_image_scan",
                    "arguments": { "imageIds": [1], "waitForCompletion": true },
                    "_meta": { "progressToken": "tok-1" }
                  }
                }
                """;
        Response resp = resource.handlePost(
                bytes(callPayload),
                headers("application/json, text/event-stream"),
                security("admin"),
                "sess-sse");
        assertEquals(200, resp.getStatus());
        assertEquals(MediaType.SERVER_SENT_EVENTS_TYPE, resp.getMediaType());

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ((StreamingOutput) resp.getEntity()).write(baos);
        String sse = baos.toString(StandardCharsets.UTF_8);
        assertTrue(sse.contains("notifications/progress"));
        assertTrue(sse.contains("\"progressToken\":\"tok-1\""));
        assertTrue(sse.contains("\"id\":\"req-1\""));
        assertTrue(sse.contains("\"completed\":true"));
    }

    private static ByteArrayInputStream bytes(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static HttpHeaders headers(String accept) {
        HttpHeaders h = mock(HttpHeaders.class);
        when(h.getRequestHeader(HttpHeaders.ACCEPT)).thenReturn(List.of(accept));
        return h;
    }

    private static SecurityContext security(String username) {
        SecurityContext sc = mock(SecurityContext.class);
        Principal p = () -> username;
        when(sc.getUserPrincipal()).thenReturn(p);
        return sc;
    }
}
