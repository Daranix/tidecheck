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

/** Runs with SQLite: use {@code mvn verify -Pintegration}. */
@QuarkusTest
@Tag("integration")
@TestProfile(ApiIntegrationTest.SqliteTestProfile.class)
class ApiIntegrationTest {

    public static final class SqliteTestProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "sqlite";
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of();
        }
    }

    @Inject
    ScanJobService jobService;

    @Inject
    ScheduledScanTrigger scheduledScanTrigger;

    @Inject
    EntityManager em;

    /**
     * The test profile shares one in-memory SQLite database for the whole class, so each test
     * starts from an empty state. The bootstrap admin (and its settings) is preserved because
     * every test signs in as it.
     */
    @BeforeEach
    void resetDatabase() {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("PRAGMA defer_foreign_keys = ON").executeUpdate();
            List<String> keep = List.of("users", "user_identities", "app_settings", "flyway_schema_history");
            @SuppressWarnings("unchecked")
            List<String> tables = em.createNativeQuery(
                    "select name from sqlite_master where type = 'table' and name not like 'sqlite_%'")
                    .getResultList();
            for (String table : tables) {
                if (!keep.contains(table)) {
                    em.createNativeQuery("delete from \"" + table + "\"").executeUpdate();
                }
            }
            em.createNativeQuery(
                    "delete from user_identities where user_id in (select id from users where username <> 'admin')")
                    .executeUpdate();
            em.createNativeQuery("delete from users where username <> 'admin'").executeUpdate();
        });
    }

    @Test
    void anonymousRequestIsDenied() {
        given()
                .when().get("/api/dashboard")
                .then()
                .statusCode(401)
                .body("error", equalTo("unauthorized"));
    }

    @Test
    void unknownApiPathNeverServesHtml() {
        given()
                .cookie("tc_access", loginCookie())
                .when().get("/api/does-not-exist")
                .then()
                .statusCode(404);
    }

    @Test
    void openApiDocumentsRealSuccessAndErrorContracts() {
        Map<String, Object> openApi = given()
                .when().get("/q/openapi?format=json")
                .then()
                .statusCode(200)
                .extract().as(Map.class);

        Map<String, Object> paths = (Map<String, Object>) openApi.get("paths");
        Map<String, Object> imagePost = operationResponses(paths, "/api/images", "post");
        assertTrue(imagePost.containsKey("201"));
        assertFalse(imagePost.containsKey("200"));
        assertTrue(((Map<String, Object>) imagePost.get("201")).containsKey("content"));

        assertTrue(operationResponses(paths, "/api/images/{id}", "delete").containsKey("204"));
        assertTrue(operationResponses(paths, "/api/schedules", "post").containsKey("201"));
        assertTrue(operationResponses(paths, "/api/users", "post").containsKey("201"));

        Map<String, Object> scanHistoryResponse = (Map<String, Object>)
                operationResponses(paths, "/api/scans", "get").get("200");
        Map<String, Object> scanHistoryContent = (Map<String, Object>) scanHistoryResponse.get("content");
        Map<String, Object> scanHistoryJson = (Map<String, Object>) scanHistoryContent.get("application/json");
        Map<String, Object> scanHistorySchema = (Map<String, Object>) scanHistoryJson.get("schema");
        assertEquals("#/components/schemas/ScanHistoryView", scanHistorySchema.get("$ref"));

        Map<String, Object> components = (Map<String, Object>) openApi.get("components");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        Map<String, Object> codeRepositoryUpdate =
                operationResponses(paths, "/api/code-repositories/{id}", "put");
        assertResponseProperties(
                codeRepositoryUpdate, "200", schemas,
                Set.of("id", "name", "gitUrl", "branch", "credentialFingerprint"));
        assertResponseProperties(codeRepositoryUpdate, "400", schemas, Set.of("error"));
        assertResponseProperties(codeRepositoryUpdate, "404", schemas, Set.of("error"));

        Map<String, Object> connectivityCheck =
                operationResponses(paths, "/api/code-repositories/connectivity", "post");
        assertResponseProperties(
                connectivityCheck, "200", schemas,
                Set.of("gitUrl", "reachable", "defaultBranch", "branches", "message"));
        assertResponseProperties(connectivityCheck, "400", schemas, Set.of("error"));

        Map<String, Object> codeAnalysisStart =
                operationResponses(paths, "/api/code-repositories/{id}/code-analysis", "post");
        assertResponseProperties(
                codeAnalysisStart, "202", schemas,
                Set.of("id", "status", "branch", "errorMessage", "findingCounts"));
        assertResponseProperties(codeAnalysisStart, "400", schemas, Set.of("error"));
        assertResponseProperties(codeAnalysisStart, "404", schemas, Set.of("error"));

        Map<String, Object> codeAnalysisHistory =
                operationResponses(paths, "/api/code-repositories/{id}/code-analysis", "get");
        Map<String, Object> historySchema = assertResponseProperties(
                codeAnalysisHistory, "200", schemas,
                Set.of("items", "totalItems", "totalPages", "page", "size"));
        Map<String, Object> historyProperties = schemaProperties(historySchema, schemas);
        Map<String, Object> historyItems = (Map<String, Object>) historyProperties.get("items");
        Map<String, Object> jobItemsSchema = (Map<String, Object>) historyItems.get("items");
        assertTrue(schemaProperties(jobItemsSchema, schemas).keySet()
                .containsAll(Set.of("id", "status", "branch")));
        assertResponseProperties(codeAnalysisHistory, "400", schemas, Set.of("error"));
        assertResponseProperties(codeAnalysisHistory, "404", schemas, Set.of("error"));

        Map<String, Object> codeAnalysisDetail =
                operationResponses(paths, "/api/code-repositories/{id}/code-analysis/{jobId}", "get");
        Map<String, Object> codeAnalysisSummary =
                operationResponses(paths, "/api/code-repositories/{id}/code-analysis/summary", "get");
        assertResponseProperties(codeAnalysisSummary, "404", schemas, Set.of("error"));
        assertResponseProperties(codeAnalysisSummary, "200", schemas, Set.of());
        Map<String, Object> detailSchema = assertResponseProperties(
                codeAnalysisDetail, "200", schemas, Set.of("job", "findings"));
        Map<String, Object> detailProperties = schemaProperties(detailSchema, schemas);
        assertTrue(schemaProperties(
                (Map<String, Object>) detailProperties.get("job"), schemas).keySet()
                .containsAll(Set.of("id", "status", "branch")));
        Map<String, Object> findingArray =
                (Map<String, Object>) detailProperties.get("findings");
        assertTrue(schemaProperties((Map<String, Object>) findingArray.get("items"), schemas).keySet()
                .containsAll(Set.of("id", "ruleId", "severity", "filePath", "startLine", "endLine")));
        assertResponseProperties(codeAnalysisDetail, "400", schemas, Set.of("error"));
        assertResponseProperties(codeAnalysisDetail, "404", schemas, Set.of("error"));

        for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
            Map<String, Object> pathItem = (Map<String, Object>) pathEntry.getValue();
            for (Map.Entry<String, Object> operationEntry : pathItem.entrySet()) {
                if (!List.of("get", "post", "put", "patch", "delete").contains(operationEntry.getKey())) {
                    continue;
                }
                Map<String, Object> operation = (Map<String, Object>) operationEntry.getValue();
                Map<String, Object> responses = (Map<String, Object>) operation.get("responses");
                for (String code : List.of("200", "201", "202")) {
                    if (!responses.containsKey(code)) {
                        continue;
                    }
                    Map<String, Object> response = (Map<String, Object>) responses.get(code);
                    Map<String, Object> content = (Map<String, Object>) response.get("content");
                    if (content == null) {
                        continue;
                    }
                    Map<String, Object> jsonMedia = (Map<String, Object>) content.get("application/json");
                    if (jsonMedia == null) {
                        continue;
                    }
                    Map<String, Object> schema = (Map<String, Object>) jsonMedia.get("schema");
                    assertTrue(
                            schema != null && (!schema.isEmpty()),
                            pathEntry.getKey() + " " + operationEntry.getKey().toUpperCase()
                                    + " " + code + " has an empty application/json schema");
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> operationResponses(
            Map<String, Object> paths,
            String path,
            String method) {
        Map<String, Object> pathItem = (Map<String, Object>) paths.get(path);
        Map<String, Object> operation = (Map<String, Object>) pathItem.get(method);
        return (Map<String, Object>) operation.get("responses");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> assertResponseProperties(
            Map<String, Object> responses,
            String code,
            Map<String, Object> schemas,
            Set<String> expectedProperties) {
        Map<String, Object> response = (Map<String, Object>) responses.get(code);
        assertNotNull(response, "missing OpenAPI response " + code);
        Map<String, Object> content = (Map<String, Object>) response.get("content");
        assertNotNull(content, "missing JSON response content for " + code);
        Map<String, Object> json = (Map<String, Object>) content.get("application/json");
        assertNotNull(json, "missing application/json response for " + code);
        Map<String, Object> schema = (Map<String, Object>) json.get("schema");
        assertNotNull(schema, "missing JSON schema for response " + code);
        assertFalse(schema.isEmpty(), "empty JSON schema for response " + code);
        Map<String, Object> properties = schemaProperties(schema, schemas);
        assertTrue(
                properties.keySet().containsAll(expectedProperties),
                "response " + code + " schema missing properties " + expectedProperties
                        + "; found " + properties.keySet());
        return schema;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> schemaProperties(
            Map<String, Object> schema,
            Map<String, Object> schemas) {
        Object ref = schema.get("$ref");
        if (ref instanceof String reference && reference.startsWith("#/components/schemas/")) {
            return schemaProperties(
                    (Map<String, Object>) schemas.get(reference.substring("#/components/schemas/".length())),
                    schemas);
        }
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        return properties == null ? Map.of() : properties;
    }

    @Test
    void invalidCredentialsAreRejected() {
        given()
                .contentType("application/json")
                .body(Map.of("username", "admin", "password", "wrong"))
                .when().post("/api/auth/login")
                .then()
                .statusCode(401)
                .body("error", equalTo("invalid credentials"));
    }

    @Test
    void successfulLoginSetsHttpOnlySessionCookie() {
        given()
                .contentType("application/json")
                .body(Map.of("username", "admin", "password", "s3cret"))
                .when().post("/api/auth/login")
                .then()
                .statusCode(200)
                .cookie("tc_access", org.hamcrest.Matchers.not(equalTo("")))
                .body("username", equalTo("admin"))
                .body("role", equalTo("ADMIN"));
    }

    @Test
    void authConfigMeAndDisabledOidcContractWork() {
        given()
                .when().get("/api/auth/config")
                .then()
                .statusCode(200)
                .body("ssoEnabled", equalTo(false))
                .body("providerName", equalTo("Single sign-on"));

        given()
                .redirects().follow(false)
                .when().get("/api/auth/oidc/login")
                .then()
                .statusCode(401)
                .body("error", equalTo("unauthorized"));

        given()
                .cookie("tc_access", loginCookie())
                .when().get("/api/auth/me")
                .then()
                .statusCode(200)
                .body("username", equalTo("admin"))
                .body("role", equalTo("ADMIN"))
                .body("authSource", equalTo("LOCAL"))
                .body("hasPassword", equalTo(true));
    }

    @Test
    void userManagementRoleGuardsAndRevocationWorkEndToEnd() {
        String adminCookie = loginCookie();

        String memberId = given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of(
                        "username", "member-int",
                        "email", "member-int@acme.test",
                        "role", "MEMBER",
                        "password", "member-secret-123"))
                .when().post("/api/users")
                .then()
                .statusCode(201)
                .body("role", equalTo("MEMBER"))
                .extract().path("id");

        // Duplicate username -> 409
        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of(
                        "username", "member-int",
                        "email", "other-int@acme.test",
                        "password", "member-secret-123"))
                .when().post("/api/users")
                .then()
                .statusCode(409)
                .body("error", equalTo("username already exists"));

        String memberCookie1 = loginCookie("member-int", "member-secret-123");
        String memberCookie2 = loginCookie("member-int", "member-secret-123");

        // MEMBER receives 403 across /api/users verbs, keeps /api/images access
        given().cookie("tc_access", memberCookie1).when().get("/api/users").then().statusCode(403);
        given().cookie("tc_access", memberCookie1)
                .contentType("application/json")
                .body(Map.of("username", "x", "password", "valid-password-123"))
                .when().post("/api/users").then().statusCode(403);
        given().cookie("tc_access", memberCookie1)
                .contentType("application/json")
                .body(Map.of("role", "ADMIN"))
                .when().patch("/api/users/" + memberId).then().statusCode(403);
        given().cookie("tc_access", memberCookie1)
                .when().delete("/api/users/" + memberId).then().statusCode(403);
        given().cookie("tc_access", memberCookie1)
                .when().get("/api/images").then().statusCode(200);

        // Self password change re-issues fresh cookie and invalidates other session
        String rotatedCookie = given()
                .cookie("tc_access", memberCookie1)
                .contentType("application/json")
                .body(Map.of(
                        "currentPassword", "member-secret-123",
                        "newPassword", "member-rotated-123"))
                .when().post("/api/auth/password")
                .then()
                .statusCode(200)
                .body("username", equalTo("member-int"))
                .body("role", equalTo("MEMBER"))
                .extract().cookie("tc_access");

        given().cookie("tc_access", rotatedCookie).when().get("/api/auth/me").then().statusCode(200);
        given().cookie("tc_access", memberCookie2).when().get("/api/auth/me").then().statusCode(401);

        // Self-service profile update (name and email) persists across /api/auth/me without rotating session
        given()
                .cookie("tc_access", rotatedCookie)
                .contentType("application/json")
                .body(Map.of("displayName", "Member Operator", "email", "member-updated@acme.test"))
                .when().patch("/api/auth/profile")
                .then()
                .statusCode(200)
                .body("username", equalTo("member-int"))
                .body("displayName", equalTo("Member Operator"))
                .body("email", equalTo("member-updated@acme.test"));

        given()
                .cookie("tc_access", rotatedCookie)
                .when().get("/api/auth/me")
                .then()
                .statusCode(200)
                .body("displayName", equalTo("Member Operator"))
                .body("email", equalTo("member-updated@acme.test"));

        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of("displayName", "Admin", "email", "MEMBER-UPDATED@ACME.TEST"))
                .when().patch("/api/auth/profile")
                .then()
                .statusCode(409)
                .body("error", equalTo("email already in use"));

        // Admin reset invalidates target session while admin stays authenticated
        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of("password", "admin-reset-password-1"))
                .when().post("/api/users/" + memberId + "/password")
                .then()
                .statusCode(204);
        given().cookie("tc_access", rotatedCookie).when().get("/api/auth/me").then().statusCode(401);
        given().cookie("tc_access", adminCookie).when().get("/api/users").then().statusCode(200);

        // Disable rejects login
        given()
                .cookie("tc_access", adminCookie)
                .contentType("application/json")
                .body(Map.of("status", "DISABLED"))
                .when().patch("/api/users/" + memberId)
                .then()
                .statusCode(200)
                .body("status", equalTo("DISABLED"));
        given()
                .contentType("application/json")
                .body(Map.of("username", "member-int", "password", "admin-reset-password-1"))
                .when().post("/api/auth/login")
                .then()
                .statusCode(401);

        // Cleanup
        given()
                .cookie("tc_access", adminCookie)
                .when().delete("/api/users/" + memberId)
                .then()
                .statusCode(204);
    }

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

    @Test
    void registryTypesAreExposed() {
        given()
                .cookie("tc_access", loginCookie())
                .when().get("/api/registries/types")
                .then()
                .statusCode(200)
                .body("$", hasSize(8))
                .body("[0]", equalTo("DOCKER_HUB"))
                .body("[7]", equalTo("GAR"));
    }

    @Test
    void codeRepositoryContract() {
        String cookie = loginCookie();
        String id = given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "Acme Source",
                        "gitUrl", "https://github.com/acme/source.git",
                        "branch", "main",
                        "credential", "token"))
                .when().post("/api/code-repositories")
                .then()
                .statusCode(201)
                .body("gitUrl", equalTo("https://github.com/acme/source.git"))
                .body("branch", equalTo("main"))
                .body("$", not(hasKey("credential")))
                .extract().path("id");

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "Acme Source",
                        "gitUrl", "not-a-git-url",
                        "branch", "main",
                        "credential", "token"))
                .when().put("/api/code-repositories/" + id)
                .then()
                .statusCode(400)
                .body("error", containsString("Git"));
    }

    @Test
    void codeAnalysisContracts() throws InterruptedException {
        String cookie = loginCookie();
        String id = given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "Code Analysis Source",
                        "gitUrl", "http://127.0.0.1:0/private.git",
                        "branch", "main",
                        "credential", "never-return-this-secret"))
                .when().post("/api/code-repositories")
                .then().statusCode(201)
                .extract().path("id");

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "Code Analysis Source",
                        "gitUrl", "http://127.0.0.1:0/private.git",
                        "branch", "invalid branch"))
                .when().put("/api/code-repositories/" + id)
                .then().statusCode(400)
                .body("error", containsString("Branch"));

        // The API rejects an invalid branch atomically, so force it in the database to exercise
        // the analysis-time validation.
        QuarkusTransaction.requiringNew().run(() -> {
            CodeRepository repository = CodeRepository.findById(UUID.fromString(id));
            repository.branch = "invalid branch";
        });

        given()
                .cookie("tc_access", cookie)
                .when().post("/api/code-repositories/" + id + "/code-analysis")
                .then()
                .statusCode(400)
                .body("error", containsString("Branch"));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "Code Analysis Source",
                        "gitUrl", "http://127.0.0.1:0/private.git",
                        "branch", "main"))
                .when().put("/api/code-repositories/" + id)
                .then().statusCode(200);

        String jobId = given()
                .cookie("tc_access", cookie)
                .when().post("/api/code-repositories/" + id + "/code-analysis")
                .then()
                .statusCode(202)
                .body("branch", equalTo("main"))
                .body("status", equalTo("QUEUED"))
                .body("$", not(hasKey("codeCredential")))
                .extract().path("id");

        String finalStatus = "QUEUED";
        for (int attempt = 0; attempt < 50
                && ("QUEUED".equals(finalStatus) || "RUNNING".equals(finalStatus)); attempt++) {
            finalStatus = given()
                    .cookie("tc_access", cookie)
                    .when().get("/api/code-repositories/" + id + "/code-analysis/" + jobId)
                    .then().statusCode(200)
                    .extract().path("job.status");
            if ("QUEUED".equals(finalStatus) || "RUNNING".equals(finalStatus)) {
                Thread.sleep(50);
            }

        }
        assertEquals("FAILED", finalStatus);

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-repositories/" + id + "/code-analysis")
                .then()
                .statusCode(200)
                .body("items", hasSize(1))
                .body("items.id", hasItem(jobId))
                .body("items.branch", hasItem("main"));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-repositories/" + id + "/code-analysis/" + jobId)
                .then()
                .statusCode(200)
                .body("job.id", equalTo(jobId))
                .body("job.findingCounts", notNullValue())
                .body("findings", notNullValue());

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-repositories/" + id + "/code-analysis/summary")
                .then()
                .statusCode(200)
                .body("latestJob.id", equalTo(jobId))
                .body("latestJob.status", equalTo("FAILED"))
                .body("job", nullValue())
                .body("inventory", nullValue());

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-repositories/" + UUID.randomUUID() + "/code-analysis/summary")
                .then().statusCode(404);
    }

    @Test
    void codeAnalysisFileServesStoredSourceWithItsFindings() {
        String cookie = loginCookie();
        CodeAnalysisFileFixture fixture = persistCodeAnalysisFileFixture();

        try {
            given()
                    .cookie("tc_access", cookie)
                    .queryParam("path", "src/auth.ts")
                    .when().get("/api/code-repositories/" + fixture.codeRepositoryId()
                            + "/code-analysis/" + fixture.jobId() + "/file")
                    .then()
                    .statusCode(200)
                    .body("path", equalTo("src/auth.ts"))
                    .body("language", equalTo("TypeScript"))
                    .body("lineCount", equalTo(3))
                    .body("truncated", equalTo(false))
                    .body("content", containsString("eval(userInput)"))
                    .body("findings", hasSize(1))
                    .body("findings[0].startLine", equalTo(2))
                    .body("findings[0].severity", equalTo("HIGH"));

            given()
                    .cookie("tc_access", cookie)
                    .queryParam("path", "src/clean.ts")
                    .when().get("/api/code-repositories/" + fixture.codeRepositoryId()
                            + "/code-analysis/" + fixture.jobId() + "/file")
                    .then().statusCode(404);

            given()
                    .cookie("tc_access", cookie)
                    .queryParam("path", "src/auth.ts")
                    .when().get("/api/code-repositories/" + fixture.codeRepositoryId()
                            + "/code-analysis/" + UUID.randomUUID() + "/file")
                    .then().statusCode(404);
        } finally {
            // The suite shares one SQLite database, and other tests count every code finding.
            deleteCodeAnalysisFixture(fixture.codeRepositoryId(), fixture.jobId());
        }
    }

    @Test
    void clearOldCodeAnalysesKeepsLatestCompletedRunAndItsFindings() {
        String cookie = loginCookie();
        CodeAnalysisFileFixture fixture = persistCodeAnalysisFileFixture();
        Instant base = Instant.now().minusSeconds(600);
        CodeAnalysisJob oldCompleted =
                persistOldCodeAnalysisJob(fixture.codeRepositoryId(), CodeAnalysisJob.Status.COMPLETED, base);
        CodeAnalysisJob oldFailed =
                persistOldCodeAnalysisJob(fixture.codeRepositoryId(), CodeAnalysisJob.Status.FAILED, base.plusSeconds(60));

        try {
            given()
                    .cookie("tc_access", cookie)
                    .when().delete("/api/code-repositories/" + fixture.codeRepositoryId() + "/code-analysis/old")
                    .then()
                    .statusCode(200)
                    .body("deleted", equalTo(2));

            given()
                    .cookie("tc_access", cookie)
                    .when().get("/api/code-repositories/" + fixture.codeRepositoryId() + "/code-analysis")
                    .then()
                    .statusCode(200)
                    .body("items", hasSize(1))
                    .body("items[0].id", equalTo(fixture.jobId().toString()))
                    .body("items[0].status", equalTo("COMPLETED"));

            assertEquals(0, CodeAnalysisFinding.count("jobId", oldCompleted.id));
            assertEquals(0, CodeAnalysisFinding.count("jobId", oldFailed.id));
            assertEquals(0, CodeAnalysisJob.count("id = ?1 or id = ?2", oldCompleted.id, oldFailed.id));

            given()
                    .cookie("tc_access", cookie)
                    .when().delete("/api/code-repositories/" + fixture.codeRepositoryId() + "/code-analysis/old")
                    .then()
                    .statusCode(200)
                    .body("deleted", equalTo(0));

            given()
                    .cookie("tc_access", cookie)
                    .when().delete("/api/code-repositories/" + UUID.randomUUID() + "/code-analysis/old")
                    .then().statusCode(404);
        } finally {
            deleteCodeAnalysisJobs(oldCompleted.id, oldFailed.id);
            deleteCodeAnalysisFixture(fixture.codeRepositoryId(), fixture.jobId());
        }
    }

    @Test
    void codeFindingsArePaginatedAndTriagedSeparatelyFromContainerFindings() {
        String cookie = loginCookie();
        CodeFindingFixture fixture = persistCodeFindingFixture();
        persistDashboardFixture("integration/container-only:1.0");

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-findings?page=1&size=1")
                .then()
                .statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].source", equalTo("CODE"))
                .body("items[0].codeRepositoryId", equalTo(fixture.codeRepositoryId().toString()))
                .body("items[0].codeRepositoryName", equalTo("Code Findings Repository"))
                .body("items[0].analysisJobId", equalTo(fixture.jobId().toString()))
                .body("items[0].filePath", equalTo("src/auth.ts"))
                .body("items[0].startLine", equalTo(12))
                .body("items[0].ruleId", equalTo("javascript.lang.security.audit.eval-detected"))
                .body("items[0].severity", equalTo("HIGH"))
                .body("items[0].status", equalTo("OPEN"))
                .body("totalItems", equalTo(2))
                .body("totalPages", equalTo(2))
                .body("page", equalTo(1))
                .body("size", equalTo(1));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/findings")
                .then()
                .statusCode(200)
                .body("items.vulnId", hasItem("CVE-2026-9999"))
                .body("items.vulnId", not(hasItem("javascript.lang.security.audit.eval-detected")));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("status", "TRIAGED"))
                .when().patch("/api/code-findings/" + fixture.secondFindingId() + "/status")
                .then()
                .statusCode(204);

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-findings?status=TRIAGED")
                .then()
                .statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].id", equalTo(fixture.secondFindingId().toString()))
                .body("items[0].status", equalTo("TRIAGED"));
    }

    @Test
    void registryCrudAndValidationWorkEndToEnd() {
        String cookie = loginCookie();
        String id = given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "wrong-docker-hub",
                        "url", "https://wrong.example.com",
                        "registryType", "DOCKER_HUB",
                        "credential", "user:token"))
                .when().post("/api/registries")
                .then().statusCode(201)
                .extract().path("id");

        given()
                .cookie("tc_access", cookie)
                .when().post("/api/registries/" + id + "/validate")
                .then()
                .statusCode(200)
                .body("valid", equalTo(false))
                .body("message", containsString("does not match"));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "wrong-docker-hub",
                        "url", "https://registry-1.docker.io",
                        "registryType", "DOCKER_HUB",
                        "credential", "",
                        "clearCredential", true))
                .when().put("/api/registries/" + id)
                .then()
                .statusCode(200)
                .body("url", equalTo("https://registry-1.docker.io"))
                .body("credentialFingerprint", nullValue());

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/registries/" + id + "/catalog")
                .then()
                .statusCode(200)
                .body("images", hasSize(0));

        given()
                .cookie("tc_access", cookie)
                .when().post("/api/registries/" + id + "/sync")
                .then()
                .statusCode(200)
                .body("discovered", equalTo(0))
                .body("added", equalTo(0));

        given()
                .cookie("tc_access", cookie)
                .when().delete("/api/registries/" + id)
                .then()
                .statusCode(204);
    }

    @Test
    void imagesAndValidationWorkAcrossListAndDelete() {
        Image image = persistImage("integration/images-list:1.0");
        String cookie = loginCookie();

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/images")
                .then()
                .statusCode(200)
                .body("items.reference", hasItem("integration/images-list:1.0"));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("reference", "   ", "architecture", "amd64"))
                .when().post("/api/images")
                .then()
                .statusCode(400);

        given()
                .cookie("tc_access", cookie)
                .when().delete("/api/images/" + image.id)
                .then()
                .statusCode(204);
    }

    @Test
    void dashboardAndFindingsEndpointsWorkWithStatusValidation() {
        FixtureIds fixture = persistDashboardFixture();
        String cookie = loginCookie();

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/dashboard")
                .then()
                .statusCode(200)
                .body("activeImages", greaterThanOrEqualTo(1))
                .body("openFindings", greaterThanOrEqualTo(1))
                .body("findingsBySeverity.HIGH", greaterThanOrEqualTo(1))
                .body("recentJobs[0].imageReference", notNullValue())
                .body("charts.severity.total", greaterThanOrEqualTo(1))
                .body("charts.severity.slices[0].severity", notNullValue())
                .body("charts.scanStatus.total", greaterThanOrEqualTo(1))
                .body("charts.scanStatus.successRate", greaterThanOrEqualTo(0))
                .body("charts.scannerActivity[0].scanner", notNullValue());

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/findings?status=OPEN")
                .then()
                .statusCode(200)
                .body("items.vulnId", hasItem("CVE-2026-9999"));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("status", "   "))
                .when().patch("/api/findings/" + fixture.findingId() + "/status")
                .then()
                .statusCode(400);

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("status", "TRIAGED"))
                .when().patch("/api/findings/" + fixture.findingId() + "/status")
                .then()
                .statusCode(204);
    }

    @Test
    void schedulesRunsAndManualScansWorkEndToEnd() {
        Image image = persistImage("integration/schedule-target:1.0");
        Image secondImage = persistImage("integration/schedule-target-two:1.0");
        String cookie = loginCookie();

        String scheduleId = given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "integration-nightly",
                        "imageId", image.id,
                        "cron", "0 3 * * *",
                        "scanners", List.of("trivy"),
                        "enabled", true))
                .when().post("/api/schedules")
                .then()
                .statusCode(201)
                .extract().path("id");

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "integration-nightly",
                        "imageId", image.id,
                        "cron", "0 */6 * * *",
                        "scanners", List.of("trivy", "grype"),
                        "enabled", false))
                .when().put("/api/schedules/" + scheduleId)
                .then()
                .statusCode(200)
                .body("enabled", equalTo(false))
                .body("cron", equalTo("0 */6 * * *"));

        Map<String, Object> allImagesPayload = new HashMap<>();
        allImagesPayload.put("name", "integration-all-images");
        allImagesPayload.put("imageId", null);
        allImagesPayload.put("cron", "0 4 * * *");
        allImagesPayload.put("scanners", List.of("trivy"));
        allImagesPayload.put("enabled", true);

        String allImagesScheduleId = given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(allImagesPayload)
                .when().post("/api/schedules")
                .then()
                .statusCode(201)
                .body("imageId", nullValue())
                .extract().path("id");

        Map<String, Object> updateToAllPayload = new HashMap<>();
        updateToAllPayload.put("name", "integration-nightly");
        updateToAllPayload.put("imageId", null);
        updateToAllPayload.put("cron", "0 */6 * * *");
        updateToAllPayload.put("scanners", List.of("trivy", "grype"));
        updateToAllPayload.put("enabled", false);

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(updateToAllPayload)
                .when().put("/api/schedules/" + scheduleId)
                .then()
                .statusCode(200)
                .body("imageId", nullValue());

        org.junit.jupiter.api.Assertions.assertTrue(
                scheduledScanTrigger.fire(UUID.fromString(allImagesScheduleId), Instant.now()));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/schedules/" + allImagesScheduleId + "/runs")
                .then()
                .statusCode(200)
                .body("items.imageId", hasItem(image.id.toString()))
                .body("items.imageId", hasItem(secondImage.id.toString()));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/schedules/" + scheduleId + "/runs")
                .then()
                .statusCode(200);

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("imageId", image.id, "scanners", List.of("trivy")))
                .when().post("/api/scans")
                .then()
                .statusCode(202)
                .body("imageReference", equalTo("integration/schedule-target:1.0"));

        given()
                .cookie("tc_access", cookie)
                .when().delete("/api/schedules/" + allImagesScheduleId)
                .then()
                .statusCode(204);

        given()
                .cookie("tc_access", cookie)
                .when().delete("/api/schedules/" + scheduleId)
                .then()
                .statusCode(204);
    }

    @Test
    void scanVisibilityEndpointsRequireSession() {
        given()
                .when().get("/api/scans/overview")
                .then()
                .statusCode(401)
                .body("error", equalTo("unauthorized"));

        given()
                .when().get("/api/scans?imageId=1")
                .then()
                .statusCode(401);
    }

    @Test
    void scanOverviewAndHistoryExposeLatestJobPerImage() {
        Image unscanned = persistImage("integration/overview-unscanned:1.0");
        OverviewFixture fixture = persistScanOverviewFixture();
        String cookie = loginCookie();

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/scans/overview")
                .then()
                .statusCode(200)
                .body("items.find { it.imageId == '" + unscanned.id + "' }.scanCount", equalTo(0))
                .body("items.find { it.imageId == '" + unscanned.id + "' }.lastJob", nullValue())
                .body("items.find { it.imageId == '" + fixture.imageId() + "' }.scanCount", equalTo(2))
                .body("items.find { it.imageId == '" + fixture.imageId() + "' }.lastJob.status", equalTo("FAILED"))
                .body("items.find { it.imageId == '" + fixture.imageId() + "' }.lastJob.errorMessage",
                        containsString("trivy: boom"));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/scans?imageId=" + fixture.imageId())
                .then()
                .statusCode(200)
                .body("items", hasSize(2))
                .body("items[0].id", equalTo(fixture.latestJobId().toString()))
                .body("items[1].id", equalTo(fixture.olderJobId().toString()))
                .body("page", equalTo(1))
                .body("totalItems", equalTo(2));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/scans?imageId=" + fixture.imageId() + "&limit=1")
                .then()
                .statusCode(200)
                .body("items", hasSize(1));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/scans?imageId=" + UUID.randomUUID())
                .then()
                .statusCode(404)
                .body("error", equalTo("image not found"));
    }

    @Test
    void interruptedRunningJobsAreRecoveredAsFailures() {
        Image image = persistImage("integration/stale-scan:1.0");
        UUID jobId = persistRunningJob(image.id);
        jobService.recoverStale();
        String cookie = loginCookie();

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/scans?imageId=" + image.id)
                .then()
                .statusCode(200)
                .body("items.find { it.id == '" + jobId + "' }.status", equalTo("FAILED"))
                .body("items.find { it.id == '" + jobId + "' }.errorMessage", containsString("interrupted"))
                .body("items.find { it.id == '" + jobId + "' }.finishedAt", notNullValue());
    }

    @Test
    void malformedCronIsRejected() {
        Image image = persistImage("integration/fixture:latest");
        String cookie = loginCookie();

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "bad-schedule",
                        "imageId", image.id,
                        "cron", "not a cron",
                        "scanners", List.of("trivy")))
                .when().post("/api/schedules")
                .then()
                .statusCode(400)
                .body("error", equalTo("Malformed cron expression: not a cron"));
    }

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

    @Transactional
    Image persistImage(String reference) {
        Image image = new Image();
        image.reference = reference;
        image.architecture = "amd64";
        image.persist();
        return image;
    }

    @Transactional
    FixtureIds persistDashboardFixture() {
        return persistDashboardFixture("integration/dashboard-fixture:1.0");
    }

    @Transactional
    FixtureIds persistDashboardFixture(String reference) {
        Image image = new Image();
        image.reference = reference;
        image.architecture = "amd64";
        image.persist();

        ScanJob job = new ScanJob();
        job.imageId = image.id;
        job.status = ScanJob.Status.COMPLETED;
        job.scanners = new String[] {"trivy"};
        job.triggeredBy = "user";
        job.persist();

        Finding finding = new Finding();
        finding.scanJobId = job.id;
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2026-9999";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.1";
        finding.detail = "Integration test finding";
        finding.status = Finding.Status.OPEN;
        finding.persist();

        return new FixtureIds(image.id, job.id, finding.id);
    }

    @Transactional
    CodeFindingFixture persistCodeFindingFixture() {
        CodeRepository repository = new CodeRepository();
        repository.name = "Code Findings Repository";
        repository.gitUrl = "https://github.com/code-findings/repository.git";
        repository.persist();

        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = repository.id;
        job.status = CodeAnalysisJob.Status.COMPLETED;
        job.branch = "main";
        job.persist();

        CodeAnalysisFinding older = new CodeAnalysisFinding();
        older.jobId = job.id;
        older.ruleId = "javascript.lang.security.audit.no-eval";
        older.severity = "MEDIUM";
        older.filePath = "src/legacy.ts";
        older.startLine = 4;
        older.endLine = 4;
        older.message = "Avoid dynamic evaluation.";
        older.persist();

        CodeAnalysisFinding latest = new CodeAnalysisFinding();
        latest.jobId = job.id;
        latest.ruleId = "javascript.lang.security.audit.eval-detected";
        latest.severity = "HIGH";
        latest.filePath = "src/auth.ts";
        latest.startLine = 12;
        latest.endLine = 12;
        latest.message = "Avoid evaluating user input.";
        latest.persist();

        return new CodeFindingFixture(repository.id, job.id, latest.id, older.id);
    }

    @Transactional
    CodeAnalysisFileFixture persistCodeAnalysisFileFixture() {
        CodeRepository repository = new CodeRepository();
        repository.name = "File Content Repository";
        repository.gitUrl = "https://github.com/code-findings/file-content.git";
        repository.persist();

        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = repository.id;
        job.status = CodeAnalysisJob.Status.COMPLETED;
        job.branch = "main";
        job.commit = "abc123";
        job.persist();

        CodeAnalysisFile file = new CodeAnalysisFile();
        file.jobId = job.id;
        file.filePath = "src/auth.ts";
        file.language = "TypeScript";
        file.lineCount = 3;
        file.persist();

        CodeAnalysisFileContent content = new CodeAnalysisFileContent();
        content.jobId = job.id;
        content.filePath = "src/auth.ts";
        content.content = "const user = input()\neval(userInput)\nreturn user\n";
        content.truncated = false;
        content.persist();

        CodeAnalysisFinding finding = new CodeAnalysisFinding();
        finding.jobId = job.id;
        finding.ruleId = "javascript.lang.security.audit.eval-detected";
        finding.severity = "HIGH";
        finding.filePath = "src/auth.ts";
        finding.startLine = 2;
        finding.endLine = 2;
        finding.message = "Avoid evaluating user input.";
        finding.persist();

        return new CodeAnalysisFileFixture(repository.id, job.id, finding.id);
    }

    @Transactional
    CodeAnalysisJob persistOldCodeAnalysisJob(
            UUID codeRepositoryId, CodeAnalysisJob.Status status, Instant createdAt) {
        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = codeRepositoryId;
        job.status = status;
        job.branch = "main";
        job.commit = "old-commit";
        job.createdAt = createdAt;
        job.finishedAt = createdAt.plusSeconds(10);
        if (status == CodeAnalysisJob.Status.FAILED) {
            job.errorMessage = "git clone failed";
        }
        job.persist();

        if (status == CodeAnalysisJob.Status.COMPLETED) {
            CodeAnalysisFinding finding = new CodeAnalysisFinding();
            finding.jobId = job.id;
            finding.ruleId = "javascript.lang.security.audit.eval-detected";
            finding.severity = "LOW";
            finding.filePath = "src/auth.ts";
            finding.startLine = 2;
            finding.endLine = 2;
            finding.message = "Old run finding.";
            finding.persist();
        }
        return job;
    }

    @Transactional
    void deleteCodeAnalysisJobs(UUID... jobIds) {
        for (UUID jobId : jobIds) {
            CodeAnalysisFinding.delete("jobId", jobId);
            CodeAnalysisFileContent.delete("jobId", jobId);
            CodeAnalysisFile.delete("jobId", jobId);
            CodeAnalysisJob.deleteById(jobId);
        }
    }

    @Transactional
    void deleteCodeAnalysisFixture(UUID codeRepositoryId, UUID jobId) {
        CodeAnalysisFinding.delete("jobId", jobId);
        CodeAnalysisFileContent.delete("jobId", jobId);
        CodeAnalysisFile.delete("jobId", jobId);
        CodeAnalysisJob.deleteById(jobId);
        CodeRepository.deleteById(codeRepositoryId);
    }

    @Transactional
    OverviewFixture persistScanOverviewFixture() {
        Image image = new Image();
        image.reference = "integration/overview-latest:1.0";
        image.architecture = "amd64";
        image.persist();

        ScanJob older = new ScanJob();
        older.imageId = image.id;
        older.status = ScanJob.Status.COMPLETED;
        older.scanners = new String[] {"trivy"};
        older.triggeredBy = "user";
        older.createdAt = Instant.now().minusSeconds(120);
        older.persist();

        ScanJob latest = new ScanJob();
        latest.imageId = image.id;
        latest.status = ScanJob.Status.FAILED;
        latest.scanners = new String[] {"trivy", "grype"};
        latest.triggeredBy = "scheduler";
        latest.errorMessage = "trivy: boom";
        latest.persist();

        return new OverviewFixture(image.id, older.id, latest.id);
    }

    @Transactional
    UUID persistRunningJob(UUID imageId) {
        ScanJob job = new ScanJob();
        job.imageId = imageId;
        job.status = ScanJob.Status.RUNNING;
        job.scanners = new String[] {"trivy"};
        job.triggeredBy = "user";
        job.startedAt = Instant.now();
        job.persist();
        return job.id;
    }

    private record FixtureIds(UUID imageId, UUID jobId, UUID findingId) {
    }

    private record CodeFindingFixture(
            UUID codeRepositoryId, UUID jobId, UUID firstFindingId, UUID secondFindingId) {
    }

    private record CodeAnalysisFileFixture(
            UUID codeRepositoryId, UUID jobId, UUID findingId) {
    }

    private record OverviewFixture(UUID imageId, UUID olderJobId, UUID latestJobId) {
    }

    private static String loginCookie() {
        return loginCookie("admin", "s3cret");
    }

    private static String loginCookie(String username, String password) {
        return given()
                .contentType("application/json")
                .body(Map.of("username", username, "password", password))
                .when().post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie("tc_access");
    }
}
