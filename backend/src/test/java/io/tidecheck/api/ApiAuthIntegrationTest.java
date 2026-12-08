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
class ApiAuthIntegrationTest extends ApiIntegrationSupport {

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

}
