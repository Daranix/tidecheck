package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.domain.Rejected;
import java.util.Optional;

/**
 * Length-based password policy following NIST SP 800-63B: length, no composition rules, and
 * two cheap sanity checks that catch the most common operational mistakes.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    /**
     * @return the reason the password is rejected, or empty when it is acceptable
     */
    public static Optional<String> validate(char[] password, String username, String currentHash) {
        if (password == null || password.length == 0 || isBlank(password)) {
            return Optional.of("password is blank");
        }
        if (password.length < MIN_LENGTH) {
            return Optional.of("password too short");
        }
        if (password.length > MAX_LENGTH) {
            return Optional.of("password too long");
        }
        if (username != null && equalsIgnoreCase(password, username)) {
            return Optional.of("password must differ from username");
        }
        if (currentHash != null && PasswordHasher.matches(password, currentHash)) {
            return Optional.of("password must differ from the current password");
        }
        return Optional.empty();
    }

    private static boolean isBlank(char[] password) {
        for (char value : password) {
            if (!Character.isWhitespace(value)) {
                return false;
            }
        }
        return true;
    }

    private static boolean equalsIgnoreCase(char[] password, String candidate) {
        if (password.length != candidate.length()) {
            return false;
        }
        for (int index = 0; index < password.length; index++) {
            if (Character.toLowerCase(password[index]) != Character.toLowerCase(candidate.charAt(index))) {
                return false;
            }
        }
        return true;
    }
}
