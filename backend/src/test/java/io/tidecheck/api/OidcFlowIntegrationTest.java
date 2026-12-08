package io.tidecheck.api;

import io.tidecheck.feature.auth.domain.AuthSource;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.oidc.server.OidcWiremockTestResource;
import io.restassured.response.Response;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * End-to-end OpenID Connect authorization code flow against {@link OidcWiremockTestResource}.
 * Requires PostgreSQL Dev Services (Docker): run with {@code mvn verify -Pintegration}.
 */
@QuarkusTest
@Tag("integration")
@TestProfile(OidcFlowIntegrationTest.OidcTestProfile.class)
@QuarkusTestResource(value = OidcFlowIntegrationTest.OidcServerResource.class, restrictToAnnotatedClass = true)
class OidcFlowIntegrationTest {

    private static final Pattern STATE_PATTERN = Pattern.compile("name=\"state\" value=\"([^\"]+)\"");
    private static final Pattern REDIRECT_PATTERN = Pattern.compile("name=\"redirect_uri\" value=\"([^\"]+)\"");

    @Test
    void oidcLoginProvisionsMemberIssuesLocalCookieAndReusesAccountOnSecondLogin() {
        given()
                .when().get("/api/auth/config")
                .then()
                .statusCode(200)
                .body("ssoEnabled", equalTo(true))
                .body("providerName", equalTo("Test SSO"));

        String firstCookie = performOidcLogin();
        assertNotNull(firstCookie);

        given()
                .cookie("tc_access", firstCookie)
                .when().get("/api/auth/me")
                .then()
                .statusCode(200)
                .body("username", equalTo("alice"))
                .body("role", equalTo("MEMBER"))
                .body("authSource", equalTo("OIDC"))
                .body("hasPassword", equalTo(false));

        given()
                .cookie("tc_access", firstCookie)
                .when().get("/api/users")
                .then()
                .statusCode(403)
                .body("error", equalTo("forbidden"));

        given()
                .cookie("tc_access", firstCookie)
                .contentType("application/json")
                .body(Map.of("currentPassword", "any", "newPassword", "valid-new-password-1"))
                .when().post("/api/auth/password")
                .then()
                .statusCode(409)
                .body("error", equalTo("account has no local password"));

        // Second SSO sign-in reuses the existing alice account without creating alice-2
        String secondCookie = performOidcLogin();
        assertNotNull(secondCookie);

        given()
                .cookie("tc_access", secondCookie)
                .when().get("/api/auth/me")
                .then()
                .statusCode(200)
                .body("username", equalTo("alice"))
                .body("authSource", equalTo("OIDC"));
    }

    private static String performOidcLogin() {
        Response loginChallenge = given()
                .redirects().follow(false)
                .when().get("/api/auth/oidc/login")
                .then()
                .statusCode(302)
                .header("Location", containsString("/auth/realms/quarkus"))
                .extract().response();

        Map<String, String> cookies = new HashMap<>(loginChallenge.getCookies());
        String authorizeLocation = loginChallenge.getHeader("Location");

        Response formResponse = given()
                .redirects().follow(false)
                .when().get(authorizeLocation)
                .then()
                .statusCode(200)
                .extract().response();

        String html = formResponse.asString();
        String state = URLDecoder.decode(extract(STATE_PATTERN, html), StandardCharsets.UTF_8);
        String redirectUri = URLDecoder.decode(extract(REDIRECT_PATTERN, html), StandardCharsets.UTF_8);
        URI authUri = URI.create(authorizeLocation);
        String wiremockBase = authUri.getScheme() + "://" + authUri.getAuthority();

        Response idpRedirect = given()
                .redirects().follow(false)
                .queryParam("state", state)
                .queryParam("redirect_uri", redirectUri)
                .when().get(wiremockBase + "/login")
                .then()
                .statusCode(302)
                .extract().response();

        String callbackUrl = idpRedirect.getHeader("Location");
        Response callbackResponse = given()
                .urlEncodingEnabled(false)
                .redirects().follow(false)
                .cookies(cookies)
                .when().get(callbackUrl)
                .then()
                .statusCode(302)
                .extract().response();

        cookies.putAll(callbackResponse.getCookies());
        String restoredPath = callbackResponse.getHeader("Location");

        Response finalLogin = given()
                .redirects().follow(false)
                .cookies(cookies)
                .when().get(restoredPath)
                .then()
                .statusCode(302)
                .extract().response();

        assertEquals("/", URI.create(finalLogin.getHeader("Location")).getPath());
        String sessionCookie = finalLogin.getCookie("tc_access");
        assertTrue(sessionCookie != null && !sessionCookie.isBlank());
        return sessionCookie;
    }

    private static String extract(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), "Pattern not found in WireMock login form");
        return matcher.group(1);
    }

    public static final class OidcTestProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.ofEntries(
                    Map.entry("quarkus.oidc.tenant-enabled", "true"),
                    Map.entry("quarkus.oidc.discovery-enabled", "true"),
                    Map.entry("quarkus.oidc.client-id", "quarkus-app"),
                    Map.entry("quarkus.oidc.credentials.secret", "secret"),
                    Map.entry("quarkus.oidc.token.issuer", "any"),
                    Map.entry("tidecheck.oidc.enabled", "true"),
                    Map.entry("tidecheck.oidc.issuer-url", "https://server.example.com"),
                    Map.entry("tidecheck.oidc.client-id", "quarkus-app"),
                    Map.entry("tidecheck.oidc.client-secret", "secret"),
                    Map.entry("tidecheck.oidc.provider-name", "Test SSO"),
                    Map.entry("tidecheck.oidc.jit-provision", "true"),
                    Map.entry("tidecheck.oidc.link-by-email", "false"));
        }
    }

    public static final class OidcServerResource implements QuarkusTestResourceLifecycleManager {
        private final OidcWiremockTestResource delegate = new OidcWiremockTestResource();

        @Override
        public Map<String, String> start() {
            Map<String, String> started = new HashMap<>(delegate.start());
            String keycloakUrl = started.get("keycloak.url");
            if (keycloakUrl != null) {
                String authServerUrl = keycloakUrl.endsWith("/realms/quarkus")
                        ? keycloakUrl
                        : keycloakUrl + "/realms/quarkus";
                started.put("quarkus.oidc.auth-server-url", authServerUrl);
            }
            return started;
        }

        @Override
        public void stop() {
            delegate.stop();
        }
    }
}
