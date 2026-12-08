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
class ApiRegistryIntegrationTest extends ApiIntegrationSupport {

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

}
