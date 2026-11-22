package io.tidecheck.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.NewCookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Stateless HS256 JWT token issuer and verifier. Password verification lives in
 * {@link UserService}; this service issues and validates signed JWTs.
 *
 * <p>Tokens carry the authentication source and the account's revocation epoch. The epoch is
 * compared against the stored row by {@link SessionFilter}, so a password change, a demotion or
 * a disable takes effect on the next request instead of waiting for the token to expire.
 */
@ApplicationScoped
public class AuthService {

    public enum Source {
        LOCAL,
        OIDC,
        API_KEY
    }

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

    public NewCookie sessionCookie(String token) {
        return sessionCookie(token, Math.toIntExact(sessionTtl.getSeconds()));
    }

    public NewCookie sessionCookie(String token, int maxAge) {
        return new NewCookie.Builder(cookieName)
                .value(token)
                .path("/")
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAge)
                .build();
    }

    public NewCookie clearedSessionCookie() {
        return sessionCookie("", 0);
    }

    public String issueSession(String username, Source source, int sessionEpoch) {
        return issueToken(username, source, sessionEpoch);
    }

    public String issueToken(String username, Source source, int sessionEpoch) {
        long nowSec = Instant.now().getEpochSecond();
        long expSec = Instant.now().plus(sessionTtl).getEpochSecond();
        try {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("iss", "tidecheck");
            claims.put("sub", username);
            claims.put("src", source.name());
            claims.put("ep", sessionEpoch);
            claims.put("iat", nowSec);
            claims.put("exp", expSec);
            byte[] payloadBytes = JSON.writeValueAsBytes(claims);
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
            JsonNode epoch = payload.get("ep");
            long expSec = payload.path("exp").asLong(0L);
            if (subject.isBlank() || epoch == null || !epoch.canConvertToInt() || expSec <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            Optional<Source> source = parseSource(payload.path("src").asText(""));
            if (source.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new Session(
                    subject, source.get(), epoch.asInt(), Instant.ofEpochSecond(expSec)));
        } catch (IllegalArgumentException | GeneralSecurityException | IOException exception) {
            return Optional.empty();
        }
    }

    private static Optional<Source> parseSource(String value) {
        for (Source candidate : Source.values()) {
            if (candidate.name().equals(value)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    private byte[] sign(String payload) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(MAC_ALGORITHM);
        mac.init(new SecretKeySpec(sessionSecret, MAC_ALGORITHM));
        return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }

    public record Session(String username, Source source, int sessionEpoch, Instant expiresAt) {
    }
}
