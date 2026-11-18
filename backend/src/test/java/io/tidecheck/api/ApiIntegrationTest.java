package io.tidecheck.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import io.quarkus.test.junit.QuarkusTest;
import io.tidecheck.domain.Image;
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
    void registryValidationUsesProviderAdapter() {
        Integer id = given()
                .cookie("tidecheck_session", loginCookie())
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
                .cookie("tidecheck_session", loginCookie())
                .when().post("/api/repositories/" + id + "/validate")
                .then()
                .statusCode(200)
                .body("valid", equalTo(false))
                .body("message", org.hamcrest.Matchers.containsString("does not match"));
    }

    private static String loginCookie() {
        return given()
                .contentType("application/json")
                .body(Map.of("username", "admin", "password", "s3cret"))
                .when().post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie("tidecheck_session");
    }

    @Test
    @Transactional
    void malformedCronIsRejected() {
        Image image = new Image();
        image.reference = "integration/fixture:latest";
        image.architecture = "amd64";
        image.persist();

        String cookie = given()
                .contentType("application/json")
                .body(Map.of("username", "admin", "password", "s3cret"))
                .when().post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie("tidecheck_session");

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
}
