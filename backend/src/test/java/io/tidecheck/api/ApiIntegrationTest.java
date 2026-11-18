package io.tidecheck.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import io.quarkus.test.junit.QuarkusTest;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Requires Dev Services (Docker): run with {@code mvn verify -Pintegration}. */
@QuarkusTest
@Tag("integration")
class ApiIntegrationTest {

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
                .cookie("tidecheck_session", loginCookie())
                .when().get("/api/does-not-exist")
                .then()
                .statusCode(404);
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
                .cookie("tidecheck_session", org.hamcrest.Matchers.not(equalTo("")))
                .body("username", equalTo("admin"));
    }

    @Test
    void registryTypesAreExposed() {
        given()
                .cookie("tidecheck_session", loginCookie())
                .when().get("/api/repositories/types")
                .then()
                .statusCode(200)
                .body("$", hasSize(8))
                .body("[0]", equalTo("DOCKER_HUB"))
                .body("[7]", equalTo("GAR"));
    }

    @Test
    void repositoryCrudAndValidationWorkEndToEnd() {
        String cookie = loginCookie();
        Integer id = given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "wrong-docker-hub",
                        "url", "https://wrong.example.com",
                        "repositoryType", "DOCKER_HUB",
                        "credential", "user:token"))
                .when().post("/api/repositories")
                .then().statusCode(201)
                .extract().path("id");

        given()
                .cookie("tidecheck_session", cookie)
                .when().post("/api/repositories/" + id + "/validate")
                .then()
                .statusCode(200)
                .body("valid", equalTo(false))
                .body("message", containsString("does not match"));

        given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of(
                        "name", "wrong-docker-hub",
                        "url", "https://registry-1.docker.io",
                        "repositoryType", "DOCKER_HUB",
                        "credential", "",
                        "clearCredential", true))
                .when().put("/api/repositories/" + id)
                .then()
                .statusCode(200)
                .body("url", equalTo("https://registry-1.docker.io"))
                .body("credentialFingerprint", nullValue());

        given()
                .cookie("tidecheck_session", cookie)
                .when().delete("/api/repositories/" + id)
                .then()
                .statusCode(204);
    }

    @Test
    void imagesAndValidationWorkAcrossListAndDelete() {
        Image image = persistImage("integration/images-list:1.0");
        String cookie = loginCookie();

        given()
                .cookie("tidecheck_session", cookie)
                .when().get("/api/images")
                .then()
                .statusCode(200)
                .body("reference", hasItem("integration/images-list:1.0"));

        given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of("reference", "   ", "architecture", "amd64"))
                .when().post("/api/images")
                .then()
                .statusCode(400);

        given()
                .cookie("tidecheck_session", cookie)
                .when().delete("/api/images/" + image.id)
                .then()
                .statusCode(204);
    }

    @Test
    void dashboardAndFindingsEndpointsWorkWithStatusValidation() {
        FixtureIds fixture = persistDashboardFixture();
        String cookie = loginCookie();

        given()
                .cookie("tidecheck_session", cookie)
                .when().get("/api/dashboard")
                .then()
                .statusCode(200)
                .body("activeImages", greaterThanOrEqualTo(1))
                .body("openFindings", greaterThanOrEqualTo(1))
                .body("findingsBySeverity.HIGH", greaterThanOrEqualTo(1))
                .body("recentJobs[0].imageReference", notNullValue());

        given()
                .cookie("tidecheck_session", cookie)
                .when().get("/api/findings?status=OPEN")
                .then()
                .statusCode(200)
                .body("vulnId", hasItem("CVE-2026-9999"));

        given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of("status", "   "))
                .when().patch("/api/findings/" + fixture.findingId() + "/status")
                .then()
                .statusCode(400);

        given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of("status", "TRIAGED"))
                .when().patch("/api/findings/" + fixture.findingId() + "/status")
                .then()
                .statusCode(204);
    }

    @Test
    void schedulesRunsAndManualScansWorkEndToEnd() {
        Image image = persistImage("integration/schedule-target:1.0");
        String cookie = loginCookie();

        Integer scheduleId = given()
                .cookie("tidecheck_session", cookie)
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
                .cookie("tidecheck_session", cookie)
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

        given()
                .cookie("tidecheck_session", cookie)
                .when().get("/api/schedules/" + scheduleId + "/runs")
                .then()
                .statusCode(200);

        given()
                .cookie("tidecheck_session", cookie)
                .contentType("application/json")
                .body(Map.of("imageId", image.id, "scanners", List.of("trivy")))
                .when().post("/api/scans")
                .then()
                .statusCode(202)
                .body("imageReference", equalTo("integration/schedule-target:1.0"));

        given()
                .cookie("tidecheck_session", cookie)
                .when().delete("/api/schedules/" + scheduleId)
                .then()
                .statusCode(204);
    }

    @Test
    void malformedCronIsRejected() {
        Image image = persistImage("integration/fixture:latest");
        String cookie = loginCookie();

        given()
                .cookie("tidecheck_session", cookie)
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
        Image image = new Image();
        image.reference = "integration/dashboard-fixture:1.0";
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

    private record FixtureIds(Long imageId, Long jobId, Long findingId) {
    }

    private static String loginCookie() {
        return given()
                .contentType("application/json")
                .body(Map.of("username", "admin", "password", "s3cret"))
                .when().post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie("tidecheck_session");
    }
}
