package io.tidecheck.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Local credential verification and stateless signed sessions for the MVP dashboard.
 */
@ApplicationScoped
public class AuthService {

    private static final String HASH_ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String HASH_PREFIX = "pbkdf2";
    private static final int ITERATIONS = 210_000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final String SESSION_VERSION = "v1";
    private static final String MAC_ALGORITHM = "HmacSHA256";

    private final String username;
    private final String passwordHash;
    private final byte[] sessionSecret;
    private final Duration sessionTtl;
    private final String cookieName;
    private final boolean secureCookie;
    private final SecureRandom random = new SecureRandom();

    @Inject
    public AuthService(
            @ConfigProperty(name = "tidecheck.auth.username", defaultValue = "admin") String username,
            @ConfigProperty(name = "tidecheck.auth.password-hash") String passwordHash,
            @ConfigProperty(name = "tidecheck.auth.session-secret") String sessionSecret,
            @ConfigProperty(name = "tidecheck.auth.session-ttl", defaultValue = "PT12H") Duration sessionTtl,
            @ConfigProperty(name = "tidecheck.auth.cookie-name", defaultValue = "tidecheck_session") String cookieName,
            @ConfigProperty(name = "tidecheck.auth.secure-cookie", defaultValue = "false") boolean secureCookie) {
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalStateException("tidecheck.auth.password-hash is required");
        }
        if (sessionSecret == null || sessionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("tidecheck.auth.session-secret must be at least 32 bytes");
        }
        this.username = username;
        this.passwordHash = passwordHash;
        this.sessionSecret = sessionSecret.getBytes(StandardCharsets.UTF_8);
        this.sessionTtl = sessionTtl;
        this.cookieName = cookieName;
        this.secureCookie = secureCookie;
    }

    public String username() {
        return username;
    }

    public String cookieName() {
        return cookieName;
    }

    public boolean secureCookie() {
        return secureCookie;
    }

    public Duration sessionTtl() {
        return sessionTtl;
    }

    public boolean verifyCredentials(String candidateUsername, char[] password) {
        if (!username.equals(candidateUsername) || password == null) {
            return false;
        }
        String[] parts = passwordHash.split("\\$", -1);
        if (parts.length != 4 || !HASH_PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            byte[] actual = derive(password, salt, iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            return false;
        }
    }

    public String issueSession(String sessionUsername) {
        long expiresAt = Instant.now().plus(sessionTtl).toEpochMilli();
        String payload = SESSION_VERSION + "." + expiresAt + "." + sessionUsername;
        try {
            return payload + "."
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(payload));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to sign session", exception);
        }
    }

    public Optional<Session> verifySession(String token) {
        if (token == null) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 4 || !SESSION_VERSION.equals(parts[0]) || !username.equals(parts[2])) {
            return Optional.empty();
        }
        try {
            long expiresAt = Long.parseLong(parts[1]);
            if (expiresAt <= Instant.now().toEpochMilli()) {
                return Optional.empty();
            }
            String payload = parts[0] + "." + parts[1] + "." + parts[2];
            byte[] presented = Base64.getUrlDecoder().decode(parts[3]);
            if (!MessageDigest.isEqual(presented, sign(payload))) {
                return Optional.empty();
            }
            return Optional.of(new Session(parts[2], Instant.ofEpochMilli(expiresAt)));
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            return Optional.empty();
        }
    }

    public static String hashPassword(char[] password) {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        try {
            byte[] derived = derive(password, salt, ITERATIONS);
            Base64.Encoder encoder = Base64.getEncoder();
            return HASH_PREFIX + "$" + ITERATIONS + "$" + encoder.encodeToString(salt)
                    + "$" + encoder.encodeToString(derived);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to hash password", exception);
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(HASH_ALGORITHM);
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private byte[] sign(String payload) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(MAC_ALGORITHM);
        mac.init(new SecretKeySpec(sessionSecret, MAC_ALGORITHM));
        return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }

    public record Session(String username, Instant expiresAt) {
    }
}
