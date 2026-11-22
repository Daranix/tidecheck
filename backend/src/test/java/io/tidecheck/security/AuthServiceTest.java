package io.tidecheck.security;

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
        return new AuthService(SECRET, Duration.ofHours(1), "tidecheck_session", false);
    }

    @Test
    void rejectsSecretsShorterThanThirtyTwoBytes() {
        try {
            new AuthService("too-short", Duration.ofHours(1), "tidecheck_session", false);
            throw new AssertionError("Expected an IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("at least 32 bytes"));
        }
    }

    @Test
    void issuesAndVerifiesSessionWithSourceAndEpoch() {
        AuthService service = service();
        String token = service.issueSession("admin", AuthService.Source.LOCAL, 3);
        AuthService.Session session = service.verifySession(token).orElseThrow();
        assertEquals("admin", session.username());
        assertEquals(AuthService.Source.LOCAL, session.source());
        assertEquals(3, session.sessionEpoch());
        assertTrue(session.expiresAt().isAfter(Instant.now()));

        String oidcToken = service.issueToken("ada", AuthService.Source.OIDC, 0);
        AuthService.Session oidcSession = service.verifyToken(oidcToken).orElseThrow();
        assertEquals("ada", oidcSession.username());
        assertEquals(AuthService.Source.OIDC, oidcSession.source());
        assertEquals(0, oidcSession.sessionEpoch());
    }

    @Test
    void rejectsTamperedOrMalformedSession() {
        String token = service().issueSession("admin", AuthService.Source.LOCAL, 1);
        assertTrue(service().verifySession(token).isPresent());
        assertFalse(service().verifySession(token.substring(0, token.length() - 2) + "xx").isPresent());
        assertFalse(service().verifySession(null).isPresent());
        assertFalse(service().verifySession("").isPresent());
        assertFalse(service().verifySession("v1..admin.signature").isPresent());
    }

    @Test
    void rejectsTokensMissingEpochOrSourceOrExpired() throws Exception {
        long future = Instant.now().plusSeconds(3600).getEpochSecond();
        long past = Instant.now().minusSeconds(60).getEpochSecond();

        String noEpoch = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"exp\":" + future + "}");
        assertFalse(service().verifyToken(noEpoch).isPresent());

        String noSource = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"ep\":0,\"exp\":" + future + "}");
        assertFalse(service().verifyToken(noSource).isPresent());

        String invalidSource = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"SAML\",\"ep\":0,\"exp\":" + future + "}");
        assertFalse(service().verifyToken(invalidSource).isPresent());

        String nonIntEpoch = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"ep\":\"abc\",\"exp\":" + future + "}");
        assertFalse(service().verifyToken(nonIntEpoch).isPresent());

        String expired = signRaw(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"sub\":\"admin\",\"src\":\"LOCAL\",\"ep\":0,\"exp\":" + past + "}");
        assertFalse(service().verifyToken(expired).isPresent());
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
