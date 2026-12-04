package io.tidecheck.feature.auth.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    @Test
    void rejectsNullEmptyAndWhitespaceOnly() {
        assertEquals("password is blank", PasswordPolicy.validate(null, "ada", null).orElseThrow());
        assertEquals("password is blank", PasswordPolicy.validate(new char[0], "ada", null).orElseThrow());
        assertEquals("password is blank", PasswordPolicy.validate("   \t  ".toCharArray(), "ada", null).orElseThrow());
    }

    @Test
    void rejectsTooShortAndTooLong() {
        assertEquals("password too short", PasswordPolicy.validate("short-pass".toCharArray(), "ada", null).orElseThrow());
        String overLimit = "a".repeat(PasswordPolicy.MAX_LENGTH + 1);
        assertEquals("password too long", PasswordPolicy.validate(overLimit.toCharArray(), "ada", null).orElseThrow());
    }

    @Test
    void rejectsPasswordMatchingUsernameCaseInsensitively() {
        assertEquals(
                "password must differ from username",
                PasswordPolicy.validate("AdaLovelace12".toCharArray(), "adalovelace12", null).orElseThrow());
    }

    @Test
    void rejectsPasswordMatchingCurrentHash() {
        char[] current = "correct-horse-battery".toCharArray();
        String currentHash = PasswordHasher.hash(current);
        assertEquals(
                "password must differ from the current password",
                PasswordPolicy.validate("correct-horse-battery".toCharArray(), "ada", currentHash).orElseThrow());
    }

    @Test
    void acceptsValidBoundaryPasswords() {
        String minValid = "a".repeat(PasswordPolicy.MIN_LENGTH);
        String maxValid = "b".repeat(PasswordPolicy.MAX_LENGTH);
        String currentHash = PasswordHasher.hash("old-valid-password-123".toCharArray());

        assertTrue(PasswordPolicy.validate(minValid.toCharArray(), "ada", currentHash).isEmpty());
        assertTrue(PasswordPolicy.validate(maxValid.toCharArray(), "ada", currentHash).isEmpty());
    }
}
