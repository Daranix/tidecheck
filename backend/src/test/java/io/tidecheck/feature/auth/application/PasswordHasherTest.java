package io.tidecheck.feature.auth.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    @Test
    void verifiesTheOriginalPasswordOnly() {
        String hash = PasswordHasher.hash("s3cret".toCharArray());

        assertTrue(hash.startsWith("pbkdf2$210000$"));
        assertTrue(PasswordHasher.matches("s3cret".toCharArray(), hash));
        assertFalse(PasswordHasher.matches("wrong".toCharArray(), hash));
    }

    @Test
    void saltsEveryHashIndependently() {
        String first = PasswordHasher.hash("s3cret".toCharArray());
        String second = PasswordHasher.hash("s3cret".toCharArray());

        assertTrue(!first.equals(second));
        assertTrue(PasswordHasher.matches("s3cret".toCharArray(), second));
    }

    @Test
    void rejectsMalformedOrMissingHashes() {
        char[] password = "s3cret".toCharArray();

        assertFalse(PasswordHasher.matches(password, null));
        assertFalse(PasswordHasher.matches(password, ""));
        assertFalse(PasswordHasher.matches(password, "plain-text"));
        assertFalse(PasswordHasher.matches(password, "pbkdf2$not-a-number$c2FsdA==$ZGVyaXZlZA=="));
        assertFalse(PasswordHasher.matches(null, PasswordHasher.hash(password)));
    }

    @Test
    void producesStableRoundTripForSameIterationCount() {
        String hash = PasswordHasher.hash("tidecheck".toCharArray());
        String[] parts = hash.split("\\$");

        assertEquals(4, parts.length);
        assertTrue(PasswordHasher.matches("tidecheck".toCharArray(), hash));
    }
}
