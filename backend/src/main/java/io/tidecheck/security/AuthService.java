package io.tidecheck.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Stateless signed sessions for the MVP dashboard. Password verification lives in
 * {@link UserService}; this service only issues and validates the session cookie.
 */
@ApplicationScoped
public class AuthService {

    private static final String SESSION_VERSION = "v1";
    private static final String MAC_ALGORITHM = "HmacSHA256";

    private final byte[] sessionSecret;
    private final Duration sessionTtl;
    private final String cookieName;
    private final boolean secureCookie;

    @Inject
    public AuthService(
            @ConfigProperty(name = "tidecheck.auth.session-secret") String sessionSecret,
            @ConfigProperty(name = "tidecheck.auth.session-ttl", defaultValue = "PT12H") Duration sessionTtl,
            @ConfigProperty(name = "tidecheck.auth.cookie-name", defaultValue = "tidecheck_session") String cookieName,
            @ConfigProperty(name = "tidecheck.auth.secure-cookie", defaultValue = "false") boolean secureCookie) {
        if (sessionSecret == null || sessionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("tidecheck.auth.session-secret must be at least 32 bytes");
        }
        this.sessionSecret = sessionSecret.getBytes(StandardCharsets.UTF_8);
        this.sessionTtl = sessionTtl;
        this.cookieName = cookieName;
        this.secureCookie = secureCookie;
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
        if (parts.length != 4 || !SESSION_VERSION.equals(parts[0]) || parts[2].isBlank()) {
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

    private byte[] sign(String payload) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(MAC_ALGORITHM);
        mac.init(new SecretKeySpec(sessionSecret, MAC_ALGORITHM));
        return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }

    public record Session(String username, Instant expiresAt) {
    }
}
