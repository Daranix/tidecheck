package io.tidecheck.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CredentialCipherTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void roundTripsCredentials() {
        CredentialCipher cipher = new CredentialCipher(SECRET);
        byte[] plaintext = "user:password".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = cipher.encrypt(plaintext);
        assertNotEquals(new String(plaintext, StandardCharsets.UTF_8),
                new String(encrypted, StandardCharsets.UTF_8));
        assertArrayEquals(plaintext, cipher.decrypt(encrypted));
    }

    @Test
    void producesUniqueCiphertexts() {
        CredentialCipher cipher = new CredentialCipher(SECRET);
        byte[] first = cipher.encrypt("same".getBytes(StandardCharsets.UTF_8));
        byte[] second = cipher.encrypt("same".getBytes(StandardCharsets.UTF_8));
        assertNotEquals(new String(first, StandardCharsets.UTF_8),
                new String(second, StandardCharsets.UTF_8));
    }
}
