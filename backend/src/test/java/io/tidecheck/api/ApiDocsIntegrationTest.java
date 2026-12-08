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
class ApiDocsIntegrationTest extends ApiIntegrationSupport {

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

}
