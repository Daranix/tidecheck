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
class ApiCodeAnalysisIntegrationTest extends ApiIntegrationSupport {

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
                .body("items[0].message", equalTo("Avoid evaluating user input."))
                .body("items[0].severity", equalTo("HIGH"))
                .body("items[0].ignored", equalTo(false))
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
                .body(Map.of("ignored", true, "note", "false positive"))
                .when().patch("/api/code-findings/" + fixture.secondFindingId() + "/triage")
                .then()
                .statusCode(204);

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/code-findings?ignored=true")
                .then()
                .statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].id", equalTo(fixture.secondFindingId().toString()))
                .body("items[0].ignored", equalTo(true))
                .body("items[0].note", equalTo("false positive"));
    }

}
