package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.ports.out.SessionStore;
import io.tidecheck.feature.auth.domain.IssuedSession;
import io.tidecheck.feature.auth.domain.SessionRejected;
import io.tidecheck.feature.auth.domain.SessionRejection;
import io.tidecheck.domain.UserSession;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh-token families ("sessions") keyed by a stable {@code jtid}.
 *
 * <p>Rotation keeps the family id and records the previous hash: presenting it again means the
 * token was replayed, so the whole family is revoked. The absolute expiry is never renewed; the
 * idle expiry is checked on every rotation.
 */
@ApplicationScoped
public class SessionService {

    public static final Duration ABSOLUTE_TTL = Duration.ofDays(30);
    public static final Duration IDLE_TTL = Duration.ofDays(7);


    private final SessionStore SessionStore;
    private final Duration idleTtl;

    @Inject
    public SessionService() {
        this(new PanacheStore(), IDLE_TTL);
    }

    SessionService(SessionStore SessionStore, Duration idleTtl) {
        this.SessionStore = SessionStore;
        this.idleTtl = idleTtl;
    }

    @Transactional
    public IssuedSession create(UUID userId, Duration absoluteTtl) {
        Instant now = Instant.now();
        UserSession session = new UserSession();
        session.jtid = UUID.randomUUID().toString();
        session.userId = userId;
        session.createdAt = now;
        session.lastSeenAt = now;
        session.expiresAt = now.plus(absoluteTtl);
        String refreshToken = newRefreshToken();
        session.currentRefreshHash = hash(refreshToken);
        SessionStore.persist(session);
        return new IssuedSession(session, refreshToken);
    }

    @Transactional(dontRollbackOn = SessionRejected.class)
    public IssuedSession rotate(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new SessionRejected(SessionRejection.UNKNOWN);
        }
        String presented = hash(rawRefreshToken);
        Instant now = Instant.now();

        Optional<UserSession> current = SessionStore.findByCurrentHash(presented);
        if (current.isPresent()) {
            UserSession session = current.get();
            if (session.revokedAt != null) {
                throw new SessionRejected(SessionRejection.REVOKED);
            }
            if (!session.expiresAt.isAfter(now) || session.lastSeenAt.plus(idleTtl).isBefore(now)) {
                session.revokedAt = now;
                throw new SessionRejected(SessionRejection.EXPIRED);
            }
            String refreshToken = newRefreshToken();
            session.previousRefreshHash = session.currentRefreshHash;
            session.currentRefreshHash = hash(refreshToken);
            session.lastSeenAt = now;
            return new IssuedSession(session, refreshToken);
        }

        Optional<UserSession> previous = SessionStore.findByPreviousHash(presented);
        if (previous.isPresent()) {
            previous.get().revokedAt = now;
            throw new SessionRejected(SessionRejection.REUSED);
        }
        throw new SessionRejected(SessionRejection.UNKNOWN);
    }

    @Transactional
    public void revoke(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String presented = hash(rawRefreshToken);
        SessionStore.findByCurrentHash(presented)
                .or(() -> SessionStore.findByPreviousHash(presented))
                .ifPresent(session -> session.revokedAt = Instant.now());
    }

    @Transactional
    public List<UserSession> listActive(UUID userId) {
        return SessionStore.listActive(userId, Instant.now());
    }

    @Transactional
    public Optional<UserSession> current(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return Optional.empty();
        }
        return SessionStore.findByCurrentHash(hash(rawRefreshToken));
    }

    @Transactional
    public boolean revoke(UUID userId, String jtid) {
        return SessionStore.revokeOwned(userId, jtid, Instant.now()) > 0;
    }

    @Transactional
    public int revokeAll(UUID userId) {
        return SessionStore.revokeAllForUser(userId, Instant.now());
    }

    @Transactional
    public int revokeOthers(UUID userId, String keepJtid) {
        return SessionStore.revokeOthers(userId, keepJtid, Instant.now());
    }

    static String newRefreshToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static final class PanacheStore implements SessionStore {

        @Override
        public Optional<UserSession> findByCurrentHash(String hash) {
            return UserSession.find("currentRefreshHash", hash).firstResultOptional();
        }

        @Override
        public Optional<UserSession> findByPreviousHash(String hash) {
            return UserSession.find("previousRefreshHash", hash).firstResultOptional();
        }

        @Override
        public List<UserSession> listActive(UUID userId, Instant now) {
            return UserSession.list(
                    "userId = ?1 and revokedAt is null and expiresAt > ?2 order by lastSeenAt desc", userId, now);
        }

        @Override
        public void persist(UserSession session) {
            session.persist();
        }

        @Override
        public int revokeAllForUser(UUID userId, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and revokedAt is null", now, userId);
        }

        @Override
        public int revokeOthers(UUID userId, String keepJtid, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and jtid <> ?3 and revokedAt is null",
                    now, userId, keepJtid);
        }

        @Override
        public int revokeOwned(UUID userId, String jtid, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and jtid = ?3 and revokedAt is null",
                    now, userId, jtid);
        }
    }
}
