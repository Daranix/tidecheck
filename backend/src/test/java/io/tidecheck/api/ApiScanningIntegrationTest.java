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
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import jakarta.persistence.PersistenceException;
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
class ApiScanningIntegrationTest extends ApiIntegrationSupport {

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
                .when().get("/api/findings?ignored=false")
                .then()
                .statusCode(200)
                .body("items.vulnId", hasItem("CVE-2026-9999"));

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of())
                .when().patch("/api/findings/" + fixture.findingId() + "/triage")
                .then()
                .statusCode(400);

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("note", "x".repeat(501)))
                .when().patch("/api/findings/" + fixture.findingId() + "/triage")
                .then()
                .statusCode(400);

        given()
                .cookie("tc_access", cookie)
                .contentType("application/json")
                .body(Map.of("ignored", true, "note", "accepted risk"))
                .when().patch("/api/findings/" + fixture.findingId() + "/triage")
                .then()
                .statusCode(204);

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/findings?ignored=true")
                .then()
                .statusCode(200)
                .body("items[0].ignored", equalTo(true))
                .body("items[0].note", equalTo("accepted risk"));

        // The description lives in the catalog and is still searchable and exposed per source.
        given()
                .cookie("tc_access", cookie)
                .when().get("/api/findings?q=Integration")
                .then()
                .statusCode(200)
                .body("items.vulnId", hasItem("CVE-2026-9999"));

        given()
                .cookie("tc_access", cookie)
                .when().get("/api/findings")
                .then()
                .statusCode(200)
                .body("items.find { it.vulnId == 'CVE-2026-9999' }.detail",
                        equalTo("Integration test finding"))
                .body("items.find { it.vulnId == 'CVE-2026-9999' }.sources[0].scanner",
                        equalTo("trivy"))
                .body("items.find { it.vulnId == 'CVE-2026-9999' }.sources[0].description",
                        equalTo("Integration test finding"));
    }

    @Test
    void enforcesTheCatalogForeignKeysOnSqlite() {
        Number enabled = QuarkusTransaction.requiringNew()
                .call(() -> (Number) em.createNativeQuery("pragma foreign_keys").getSingleResult());
        assertEquals(1, enabled.intValue());

        String schema = QuarkusTransaction.requiringNew().call(() -> (String) em
                .createNativeQuery("select sql from sqlite_master where name = 'findings'")
                .getSingleResult());
        assertTrue(schema.contains(
                "foreign key (vuln_id, scanner) references vulnerability_descriptions"));

        FixtureIds fixture = persistDashboardFixture();
        assertThrows(PersistenceException.class, () -> QuarkusTransaction.requiringNew().run(() ->
                em.createNativeQuery("""
                        insert into findings (id, scan_job_id, scanner, vuln_id, severity, component, ignored)
                        values ('018f4c1e-aaaa-7c3b-9a4e-000000000001', ?1, 'grype', 'CVE-UNKNOWN', 'HIGH', 'openssl', 0)
                        """)
                        .setParameter(1, fixture.jobId().toString())
                        .executeUpdate()));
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

}
