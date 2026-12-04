package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.adapters.in.SessionFilter;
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
 * Stateless HS256 JWT issuer and verifier for the short-lived access token, plus the cookie
 * builders for the access and refresh tokens.
 *
 * <p>The access token carries the authentication source, the account's revocation epoch and the
 * {@code jti} (session family id). {@link SessionFilter} compares the epoch against the stored row,
 * so a password change, a demotion or a disable takes effect on the next request. Refresh rotation
 * lives in {@link SessionService}.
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
    private final Duration accessTtl;
    private final String accessCookieName;
    private final String refreshCookieName;
    private final boolean secureCookie;

    @Inject
    public AuthService(
            @ConfigProperty(name = "tidecheck.auth.session-secret") String sessionSecret,
            @ConfigProperty(name = "tidecheck.auth.access-ttl", defaultValue = "PT15M") Duration accessTtl,
            @ConfigProperty(name = "tidecheck.auth.access-cookie-name", defaultValue = "tc_access") String accessCookieName,
            @ConfigProperty(name = "tidecheck.auth.refresh-cookie-name", defaultValue = "tc_refresh") String refreshCookieName,
            @ConfigProperty(name = "tidecheck.auth.secure-cookie", defaultValue = "false") boolean secureCookie) {
        if (sessionSecret == null || sessionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("tidecheck.auth.session-secret must be at least 32 bytes");
        }
        this.sessionSecret = sessionSecret.getBytes(StandardCharsets.UTF_8);
        this.accessTtl = accessTtl;
        this.accessCookieName = accessCookieName;
        this.refreshCookieName = refreshCookieName;
        this.secureCookie = secureCookie;
    }

    public Duration accessTtl() {
        return accessTtl;
    }

    public String accessCookieName() {
        return accessCookieName;
    }

    public String refreshCookieName() {
        return refreshCookieName;
    }

    public boolean secureCookie() {
        return secureCookie;
    }

    public NewCookie accessCookie(String token) {
        return accessCookie(token, Math.toIntExact(accessTtl.getSeconds()));
    }

    public NewCookie accessCookie(String token, int maxAge) {
        return cookie(accessCookieName, token, "/", maxAge);
    }

    public NewCookie clearedAccessCookie() {
        return accessCookie("", 0);
    }

    public NewCookie refreshCookie(String token, int maxAge) {
        return cookie(refreshCookieName, token, "/api/auth", maxAge);
    }

    public NewCookie clearedRefreshCookie() {
        return refreshCookie("", 0);
    }

    private NewCookie cookie(String name, String value, String path, int maxAge) {
        return new NewCookie.Builder(name)
                .value(value)
                .path(path)
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAge)
                .build();
    }

    public String issueAccess(String username, Source source, int sessionEpoch, String jtid) {
        long nowSec = Instant.now().getEpochSecond();
        long expSec = Instant.now().plus(accessTtl).getEpochSecond();
        try {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("iss", "tidecheck");
            claims.put("sub", username);
            claims.put("src", source.name());
            claims.put("ep", sessionEpoch);
            claims.put("jti", jtid);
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

    public Optional<AccessToken> verifyAccess(String token) {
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
            String jtid = payload.path("jti").asText("");
            JsonNode epoch = payload.get("ep");
            long expSec = payload.path("exp").asLong(0L);
            if (subject.isBlank() || jtid.isBlank() || epoch == null
                    || !epoch.canConvertToInt() || expSec <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            Optional<Source> source = parseSource(payload.path("src").asText(""));
            if (source.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new AccessToken(
                    subject, source.get(), epoch.asInt(), jtid, Instant.ofEpochSecond(expSec)));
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

    public record AccessToken(
            String username, Source source, int sessionEpoch, String jtid, Instant expiresAt) {
    }
}
