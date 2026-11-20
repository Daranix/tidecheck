package io.tidecheck.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Stateless HS256 JWT token issuer and verifier. Password verification lives in
 * {@link UserService}; this service issues and validates signed JWTs.
 */
@ApplicationScoped
public class AuthService {

    private static final String JWT_HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final String MAC_ALGORITHM = "HmacSHA256";
    private static final ObjectMapper JSON = new ObjectMapper();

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
        return issueToken(sessionUsername);
    }

    public String issueToken(String username) {
        long nowSec = Instant.now().getEpochSecond();
        long expSec = Instant.now().plus(sessionTtl).getEpochSecond();
        try {
            byte[] payloadBytes = JSON.writeValueAsBytes(Map.of(
                    "iss", "tidecheck",
                    "sub", username,
                    "iat", nowSec,
                    "exp", expSec));
            String signingInput = JWT_HEADER_B64 + "."
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes);
            return signingInput + "."
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(signingInput));
        } catch (JsonProcessingException | GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to sign JWT", exception);
        }
    }

    public Optional<Session> verifySession(String token) {
        return verifyToken(token);
    }

    public Optional<Session> verifyToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
            return Optional.empty();
        }
        try {
            String signingInput = parts[0] + "." + parts[1];
            byte[] presented = Base64.getUrlDecoder().decode(parts[2]);
            if (!MessageDigest.isEqual(presented, sign(signingInput))) {
                return Optional.empty();
            }
            JsonNode header = JSON.readTree(Base64.getUrlDecoder().decode(parts[0]));
            if (!"HS256".equals(header.path("alg").asText())) {
                return Optional.empty();
            }
            JsonNode payload = JSON.readTree(Base64.getUrlDecoder().decode(parts[1]));
            String subject = payload.path("sub").asText("");
            long expSec = payload.path("exp").asLong(0L);
            if (subject.isBlank() || expSec <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of(new Session(subject, Instant.ofEpochSecond(expSec)));
        } catch (IllegalArgumentException | GeneralSecurityException | IOException exception) {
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
