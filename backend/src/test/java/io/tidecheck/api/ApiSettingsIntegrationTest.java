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
class ApiSettingsIntegrationTest extends ApiIntegrationSupport {

    @Test
    void settingsAiProxyAndFindingExplanationWorkWithRoleGating() throws Exception {
        String adminCookie = loginCookie();
        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of(
                        "username", "settings-member",
                        "role", "MEMBER",
                        "password", "member-settings-123"))
                .when().post("/api/users")
                .then()
                .statusCode(201);
        String memberCookie = loginCookie("settings-member", "member-settings-123");

        FixtureIds fixture = persistDashboardFixture("integration/settings-ai-fixture:1.0");

        // Member can read settings but cannot mutate or test
        given()
                .cookie("tc_access", memberCookie)
                .when().get("/api/settings")
                .then()
                .statusCode(200)
                .body("general.defaultScanners", hasItem("trivy"))
                .body("ai.mode", equalTo("none"))
                .body("capabilities.aiChat", equalTo(false));

        given().cookie("tc_access", memberCookie)
                .contentType("application/json")
                .body(Map.of("defaultScanners", List.of("trivy")))
                .when().put("/api/settings/general")
                .then().statusCode(403).body("error", equalTo("forbidden"));

        given().cookie("tc_access", memberCookie)
                .contentType("application/json")
                .body(Map.of("mode", "none"))
                .when().put("/api/settings/ai")
                .then().statusCode(403).body("error", equalTo("forbidden"));

        given().cookie("tc_access", memberCookie)
                .when().post("/api/settings/ai/test")
                .then().statusCode(403).body("error", equalTo("forbidden"));

        // Unsupported scanner rejected on general settings & scan trigger
        given().cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of("defaultScanners", List.of("nmap")))
                .when().put("/api/settings/general")
                .then().statusCode(400).body("fields.defaultScanners", notNullValue());

        given().cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of("imageId", fixture.imageId(), "scanners", List.of("nmap")))
                .when().post("/api/scans")
                .then().statusCode(400);

        // AI endpoints return 409 when mode=none, and 404 for unknown finding
        given().cookie("tc_access", memberCookie)
                .contentType("application/json")
                .body(Map.of("messages", List.of()))
                .when().post("/api/ai/chat/completions")
                .then().statusCode(409).body("error", equalTo("ai provider is not configured"));

        given().cookie("tc_access", memberCookie)
                .when().post("/api/findings/" + UUID.randomUUID() + "/explain")
                .then().statusCode(404).body("error", equalTo("finding not found"));

        given().cookie("tc_access", memberCookie)
                .when().post("/api/findings/" + fixture.findingId() + "/explain")
                .then().statusCode(409).body("error", equalTo("ai provider is not configured"));

        AtomicReference<String> seenModel = new AtomicReference<>();
        HttpServer upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            upstream.createContext("/v1/models", exchange -> {
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            upstream.createContext("/v1/chat/completions", exchange -> {
                String req = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                seenModel.set(req);
                byte[] sse = ("data: {\"choices\":[{\"delta\":{\"content\":\"Explained\"}}]}\n\n"
                        + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, sse.length);
                exchange.getResponseBody().write(sse);
                exchange.close();
            });
            upstream.start();

            String endpoint = "http://127.0.0.1:" + upstream.getAddress().getPort() + "/v1";
            String secret = "sk-integration-secret";

            String settingsBody = given().cookie("tc_access", adminCookie)
                    .contentType("application/json")
                    .body(Map.of(
                            "mode", "openai-compatible",
                            "endpoint", endpoint,
                            "modelId", "gpt-4o-mini",
                            "apiKey", secret,
                            "reasoningEffort", "medium",
                            "requireConfirmation", false))
                    .when().put("/api/settings/ai")
                    .then()
                    .statusCode(200)
                    .body("ai.apiKeyConfigured", equalTo(true))
                    .body("capabilities.aiChat", equalTo(true))
                    .extract().asString();
            org.junit.jupiter.api.Assertions.assertFalse(settingsBody.contains(secret));

            given().cookie("tc_access", adminCookie)
                    .when().post("/api/settings/ai/test")
                    .then().statusCode(200).body("ok", equalTo(true));

            String sseOut = given()
                    .cookie("tc_access", memberCookie)
                    .header("Authorization", "Bearer server-managed")
                    .contentType("application/json")
                    .body(Map.of("model", "gpt-4o", "stream", false, "messages", List.of()))
                    .when().post("/api/ai/chat/completions")
                    .then()
                    .statusCode(200)
                    .contentType(containsString("text/event-stream"))
                    .extract().asString();
            org.junit.jupiter.api.Assertions.assertTrue(sseOut.contains("Explained"));
            org.junit.jupiter.api.Assertions.assertTrue(seenModel.get().contains("\"gpt-4o-mini\""));

            String explainOut = given().cookie("tc_access", memberCookie)
                    .when().post("/api/findings/" + fixture.findingId() + "/explain")
                    .then()
                    .statusCode(200)
                    .contentType(containsString("text/plain"))
                    .extract().asString();
            org.junit.jupiter.api.Assertions.assertEquals("Explained", explainOut);
        } finally {
            upstream.stop(0);
            given().cookie("tc_access", adminCookie)
                    .contentType("application/json")
                    .body(Map.of("mode", "none", "clearApiKey", true))
                    .when().put("/api/settings/ai")
                    .then().statusCode(200);
        }
    }

}
