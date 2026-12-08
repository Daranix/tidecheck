package io.tidecheck.api;

import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.auth.domain.AuthSource;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.tidecheck.domain.CodeAnalysisFile;
import io.tidecheck.domain.CodeAnalysisFileContent;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scheduling.adapters.out.ScheduledScanTrigger;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import io.quarkus.narayana.jta.QuarkusTransaction;
import org.junit.jupiter.api.BeforeEach;
import jakarta.transaction.Transactional;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;


@QuarkusTest
@Tag("integration")
@TestProfile(ApiIntegrationSupport.SqliteTestProfile.class)
class ApiMcpIntegrationTest extends ApiIntegrationSupport {

    @Test
    void adminApiKeysMcpEndpointAndSwaggerWorkEndToEnd() {
        String adminCookie = loginCookie();
        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of(
                        "username", "mcp-member",
                        "role", "MEMBER",
                        "password", "member-mcp-secret-123"))
                .when().post("/api/users")
                .then()
                .statusCode(201);
        String memberCookie = loginCookie("mcp-member", "member-mcp-secret-123");

        // Any authenticated account manages its own PATs
        given().cookie("tc_access", memberCookie)
                .when().get("/api/api-keys")
                .then().statusCode(200);
        given().cookie("tc_access", memberCookie)
                .contentType("application/json")
                .body(Map.of("name", "member-pat", "scopes", List.of("rest:read")))
                .when().post("/api/api-keys")
                .then().statusCode(201);

        // Admin creates an API key and receives the secret once
        var createResp = given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "integration-mcp-client",
                        "expiresInDays", 30,
                        "scopes", List.of("rest:read", "rest:write", "mcp:read", "mcp:scan", "mcp:triage", "mcp:schedule")))
                .when().post("/api/api-keys")
                .then()
                .statusCode(201)
                .body("name", equalTo("integration-mcp-client"))
                .body("secretKey", containsString("tc_"))
                .extract();
        String keyId = createResp.path("id");
        String secretKey = createResp.path("secretKey");

        // Listed keys never leak plaintext secretKey
        String listBody = given().cookie("tc_access", adminCookie)
                .when().get("/api/api-keys")
                .then()
                .statusCode(200)
                .body("name", hasItem("integration-mcp-client"))
                .extract().asString();
        org.junit.jupiter.api.Assertions.assertFalse(listBody.contains(secretKey));

        // API key authenticates against /api/mcp and /api/** via Bearer and X-API-Key
        String mcpSession = given()
                .header("Authorization", "Bearer " + secretKey)
                .header("Accept", "application/json, text/event-stream")
                .contentType("application/json")
                .body(Map.of(
                        "jsonrpc", "2.0",
                        "id", 1,
                        "method", "initialize",
                        "params", Map.of(
                                "protocolVersion", "2025-03-26",
                                "clientInfo", Map.of("name", "integration-test", "version", "1"))))
                .when().post("/api/mcp")
                .then()
                .statusCode(200)
                .body("result.serverInfo.name", equalTo("tidecheck-mcp"))
                .extract().header("Mcp-Session-Id");

        given()
                .header("Authorization", "Bearer " + secretKey)
                .header("Mcp-Session-Id", mcpSession)
                .header("Accept", "application/json, text/event-stream")
                .contentType("application/json")
                .body(Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))
                .when().post("/api/mcp")
                .then()
                .statusCode(202);

        given()
                .header("X-API-Key", secretKey)
                .header("Mcp-Session-Id", mcpSession)
                .header("Accept", "application/json, text/event-stream")
                .contentType("application/json")
                .body(Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list", "params", Map.of()))
                .when().post("/api/mcp")
                .then()
                .statusCode(200)
                .body("result.tools.name", hasItem("trigger_image_scan"))
                .body("result.tools.name", hasItem("wait_for_scan"))
                .body("result.tools.name", hasItem("search_findings"));

        FixtureIds fixture = persistDashboardFixture("integration/mcp-target:1.0");
        given()
                .header("Authorization", "Bearer " + secretKey)
                .header("Mcp-Session-Id", mcpSession)
                .header("Accept", "application/json, text/event-stream")
                .contentType("application/json")
                .body(Map.of(
                        "jsonrpc", "2.0",
                        "id", 3,
                        "method", "tools/call",
                        "params", Map.of(
                                "name", "search_findings",
                                "arguments", Map.of("scanJobId", fixture.jobId(), "q", "openssl"))))
                .log().ifValidationFails()
                .when().post("/api/mcp")
                .then()
                .statusCode(200)
                .body("result.isError", equalTo(false))
                .body("result.structuredContent.total", equalTo(1))
                .body("result.structuredContent.findings[0].vulnId", equalTo("CVE-2026-9999"));

        given()
                .header("Authorization", "Bearer " + secretKey)
                .when().get("/api/scans/" + fixture.jobId())
                .then()
                .statusCode(200)
                .body("id", equalTo(fixture.jobId().toString()))
                .body("status", equalTo("COMPLETED"));

        given()
                .header("Authorization", "Bearer " + secretKey)
                .when().get("/api/findings?scanJobId=" + fixture.jobId() + "&q=openssl")
                .then()
                .statusCode(200)
                .body("items", hasSize(1));

        // Revoking key immediately blocks further MCP/API calls
        given()
                .cookie("tc_access", adminCookie)
                .when().delete("/api/api-keys/" + keyId)
                .then()
                .statusCode(204);

        given()
                .header("Authorization", "Bearer " + secretKey)
                .contentType("application/json")
                .body(Map.of("jsonrpc", "2.0", "id", 4, "method", "tools/list", "params", Map.of()))
                .when().post("/api/mcp")
                .then()
                .statusCode(401);

        // OpenAPI spec & Swagger UI are enabled and frameable same-origin
        given()
                .when().get("/q/openapi?format=json")
                .then()
                .statusCode(200)
                .body(containsString("/api/api-keys"));

        given()
                .when().get("/q/swagger-ui/")
                .then()
                .statusCode(200)
                .header("X-Frame-Options", equalTo("SAMEORIGIN"));
    }

}
