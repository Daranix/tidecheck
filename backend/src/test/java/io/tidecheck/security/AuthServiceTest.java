package io.tidecheck.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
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
    void issuesAndVerifiesSession() {
        AuthService service = service();
        String token = service.issueSession("admin");
        AuthService.Session session = service.verifySession(token).orElseThrow();
        assertEquals("admin", session.username());
        assertTrue(session.expiresAt().isAfter(java.time.Instant.now()));
    }

    @Test
    void rejectsTamperedSession() {
        String token = service().issueSession("admin");
        assertTrue(service().verifySession(token).isPresent());
        assertFalse(service().verifySession(token.substring(0, token.length() - 2) + "xx").isPresent());
        assertFalse(service().verifySession(null).isPresent());
        assertFalse(service().verifySession("").isPresent());
        assertFalse(service().verifySession("v1..admin.signature").isPresent());
    }
}
