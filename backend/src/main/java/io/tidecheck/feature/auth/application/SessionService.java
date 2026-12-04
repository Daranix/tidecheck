package io.tidecheck.feature.auth.application;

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

    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Rejection {
        UNKNOWN,
        EXPIRED,
        REVOKED,
        REUSED
    }

    public static class SessionRejected extends RuntimeException {

        private final Rejection reason;

        public SessionRejected(Rejection reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Rejection reason() {
            return reason;
        }
    }

    public record Issued(UserSession session, String refreshToken) {
    }

    interface Store {

        Optional<UserSession> findByCurrentHash(String hash);

        Optional<UserSession> findByPreviousHash(String hash);

        List<UserSession> listActive(Long userId, Instant now);

        void persist(UserSession session);

        int revokeAllForUser(Long userId, Instant now);

        int revokeOthers(Long userId, String keepJtid, Instant now);

        int revokeOwned(Long userId, String jtid, Instant now);
    }

    private final Store store;
    private final Duration idleTtl;

    @Inject
    public SessionService() {
        this(new PanacheStore(), IDLE_TTL);
    }

    SessionService(Store store, Duration idleTtl) {
        this.store = store;
        this.idleTtl = idleTtl;
    }

    @Transactional
    public Issued create(Long userId, Duration absoluteTtl) {
        Instant now = Instant.now();
        UserSession session = new UserSession();
        session.jtid = UUID.randomUUID().toString();
        session.userId = userId;
        session.createdAt = now;
        session.lastSeenAt = now;
        session.expiresAt = now.plus(absoluteTtl);
        String refreshToken = newRefreshToken();
        session.currentRefreshHash = hash(refreshToken);
        store.persist(session);
        return new Issued(session, refreshToken);
    }

    @Transactional(dontRollbackOn = SessionRejected.class)
    public Issued rotate(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new SessionRejected(Rejection.UNKNOWN);
        }
        String presented = hash(rawRefreshToken);
        Instant now = Instant.now();

        Optional<UserSession> current = store.findByCurrentHash(presented);
        if (current.isPresent()) {
            UserSession session = current.get();
            if (session.revokedAt != null) {
                throw new SessionRejected(Rejection.REVOKED);
            }
            if (!session.expiresAt.isAfter(now) || session.lastSeenAt.plus(idleTtl).isBefore(now)) {
                session.revokedAt = now;
                throw new SessionRejected(Rejection.EXPIRED);
            }
            String refreshToken = newRefreshToken();
            session.previousRefreshHash = session.currentRefreshHash;
            session.currentRefreshHash = hash(refreshToken);
            session.lastSeenAt = now;
            return new Issued(session, refreshToken);
        }

        Optional<UserSession> previous = store.findByPreviousHash(presented);
        if (previous.isPresent()) {
            previous.get().revokedAt = now;
            throw new SessionRejected(Rejection.REUSED);
        }
        throw new SessionRejected(Rejection.UNKNOWN);
    }

    @Transactional
    public void revoke(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String presented = hash(rawRefreshToken);
        store.findByCurrentHash(presented)
                .or(() -> store.findByPreviousHash(presented))
                .ifPresent(session -> session.revokedAt = Instant.now());
    }

    @Transactional
    public List<UserSession> listActive(Long userId) {
        return store.listActive(userId, Instant.now());
    }

    @Transactional
    public Optional<UserSession> current(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return Optional.empty();
        }
        return store.findByCurrentHash(hash(rawRefreshToken));
    }

    @Transactional
    public boolean revoke(Long userId, String jtid) {
        return store.revokeOwned(userId, jtid, Instant.now()) > 0;
    }

    @Transactional
    public int revokeAll(Long userId) {
        return store.revokeAllForUser(userId, Instant.now());
    }

    @Transactional
    public int revokeOthers(Long userId, String keepJtid) {
        return store.revokeOthers(userId, keepJtid, Instant.now());
    }

    static String newRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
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

    private static final class PanacheStore implements Store {

        @Override
        public Optional<UserSession> findByCurrentHash(String hash) {
            return UserSession.find("currentRefreshHash", hash).firstResultOptional();
        }

        @Override
        public Optional<UserSession> findByPreviousHash(String hash) {
            return UserSession.find("previousRefreshHash", hash).firstResultOptional();
        }

        @Override
        public List<UserSession> listActive(Long userId, Instant now) {
            return UserSession.list(
                    "userId = ?1 and revokedAt is null and expiresAt > ?2 order by lastSeenAt desc", userId, now);
        }

        @Override
        public void persist(UserSession session) {
            session.persist();
        }

        @Override
        public int revokeAllForUser(Long userId, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and revokedAt is null", now, userId);
        }

        @Override
        public int revokeOthers(Long userId, String keepJtid, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and jtid <> ?3 and revokedAt is null",
                    now, userId, keepJtid);
        }

        @Override
        public int revokeOwned(Long userId, String jtid, Instant now) {
            return (int) UserSession.update(
                    "revokedAt = ?1 where userId = ?2 and jtid = ?3 and revokedAt is null",
                    now, userId, jtid);
        }
    }
}
