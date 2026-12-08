package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.domain.AccessToken;
import io.tidecheck.feature.auth.domain.AuthSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class AuthServiceTest {

    private static final String SECRET = "test-session-secret-at-least-thirty-two-bytes";

    private AuthService service() {
        return new AuthService(SECRET, Duration.ofHours(1), "tc_access", "tc_refresh", false);
    }

    @Test
    void rejectsSecretsShorterThanThirtyTwoBytes() {
        try {
            new AuthService("too-short", Duration.ofHours(1), "tc_access", "tc_refresh", false);
            throw new AssertionError("Expected an IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("at least 32 bytes"));
        }
    }

    @Test
    void issuesAndVerifiesAccessTokenWithSourceEpochAndSessionId() {
        AuthService service = service();
        String token = service.issueAccess("admin", AuthSource.LOCAL, 3, "jtid-1");
        AccessToken access = service.verifyAccess(token).orElseThrow();
        assertEquals("admin", access.username());
        assertEquals(AuthSource.LOCAL, access.source());
        assertEquals(3, access.sessionEpoch());
        assertEquals("jtid-1", access.jtid());
        assertTrue(access.expiresAt().isAfter(Instant.now()));

        String oidcToken = service.issueAccess("ada", AuthSource.OIDC, 0, "jtid-2");
        AccessToken oidcAccess = service.verifyAccess(oidcToken).orElseThrow();
        assertEquals("ada", oidcAccess.username());
        assertEquals(AuthSource.OIDC, oidcAccess.source());
        assertEquals(0, oidcAccess.sessionEpoch());
        assertEquals("jtid-2", oidcAccess.jtid());
    }

    @Test
    void rejectsTamperedOrMalformedAccessToken() {
        String token = service().issueAccess("admin", AuthSource.LOCAL, 1, "jtid-1");
        assertTrue(service().verifyAccess(token).isPresent());
        assertFalse(service().verifyAccess(token.substring(0, token.length() - 2) + "xx").isPresent());
        assertFalse(service().verifyAccess(null).isPresent());
        assertFalse(service().verifyAccess("").isPresent());
        assertFalse(service().verifyAccess("v1..admin.signature").isPresent());
    }

    @Test
    void rejectsTokensMissingEpochSourceSessionIdOrExpired() throws Exception {
        long future = Instant.now().plusSeconds(3600).getEpochSecond();
        long past = Instant.now().minusSeconds(60).getEpochSecond();

        String noEpoch = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"jti\":\"jtid\",\"exp\":" + future + "}");
        assertFalse(service().verifyAccess(noEpoch).isPresent());

        String noSource = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"ep\":0,\"jti\":\"jtid\",\"exp\":" + future + "}");
        assertFalse(service().verifyAccess(noSource).isPresent());

        String noSessionId = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"ep\":0,\"exp\":" + future + "}");
        assertFalse(service().verifyAccess(noSessionId).isPresent());

        String invalidSource = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"SAML\",\"ep\":0,\"jti\":\"jtid\",\"exp\":" + future + "}");
        assertFalse(service().verifyAccess(invalidSource).isPresent());

        String nonIntEpoch = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"ep\":\"abc\",\"jti\":\"jtid\",\"exp\":" + future + "}");
        assertFalse(service().verifyAccess(nonIntEpoch).isPresent());

        String expired = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"ep\":0,\"jti\":\"jtid\",\"exp\":" + past + "}");
        assertFalse(service().verifyAccess(expired).isPresent());
    }

    private static String signRaw(String headerJson, String payloadJson) throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + payload;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
        return signingInput + "." + sig;
    }
}
