package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.ports.out.SessionStore;
import io.tidecheck.feature.auth.domain.IssuedSession;
import io.tidecheck.feature.auth.domain.SessionRejected;
import io.tidecheck.feature.auth.domain.SessionRejection;
import io.tidecheck.feature.auth.domain.Rejected;
import java.util.UUID;
import io.tidecheck.feature.auth.application.SessionService;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.UserSession;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SessionServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private final Map<String, UserSession> rows = new LinkedHashMap<>();
    private final SessionStore store = new InMemoryStore(rows);
    private final SessionService service = new SessionService(store, Duration.ofDays(7));

    @Test
    void rotationKeepsTheSessionIdAndReplacesTheRefreshToken() {
        IssuedSession created = service.create(USER_ID, Duration.ofDays(30));

        IssuedSession rotated = service.rotate(created.refreshToken());

        assertEquals(created.session().jtid, rotated.session().jtid);
        assertNotEquals(created.refreshToken(), rotated.refreshToken());
        assertEquals(SessionService.hash(created.refreshToken()), rotated.session().previousRefreshHash);
    }

    @Test
    void replayingARotatedTokenRevokesTheWholeSession() {
        IssuedSession created = service.create(USER_ID, Duration.ofDays(30));
        String firstToken = created.refreshToken();
        service.rotate(firstToken);

        SessionRejected rejected =
                assertThrows(SessionRejected.class, () -> service.rotate(firstToken));

        assertEquals(SessionRejection.REUSED, rejected.reason());
        assertNotNull(rows.get(created.session().jtid).revokedAt);
    }

    @Test
    void idleExpiryRevokesTheSession() {
        IssuedSession created = service.create(USER_ID, Duration.ofDays(30));
        created.session().lastSeenAt = Instant.now().minus(Duration.ofDays(8));

        SessionRejected rejected =
                assertThrows(SessionRejected.class, () -> service.rotate(created.refreshToken()));

        assertEquals(SessionRejection.EXPIRED, rejected.reason());
        assertNotNull(rows.get(created.session().jtid).revokedAt);
    }

    @Test
    void absoluteExpiryIsNotRenewedByRotation() {
        IssuedSession created = service.create(USER_ID, Duration.ofDays(30));
        Instant absolute = created.session().expiresAt;
        service.rotate(created.refreshToken());

        assertEquals(absolute, created.session().expiresAt);
    }

    @Test
    void revokedSessionCannotRotate() {
        IssuedSession created = service.create(USER_ID, Duration.ofDays(30));
        service.revoke(created.refreshToken());

        SessionRejected rejected =
                assertThrows(SessionRejected.class, () -> service.rotate(created.refreshToken()));

        assertEquals(SessionRejection.REVOKED, rejected.reason());
    }

    @Test
    void revokeOthersKeepsOnlyTheCurrentSession() {
        IssuedSession first = service.create(USER_ID, Duration.ofDays(30));
        IssuedSession second = service.create(USER_ID, Duration.ofDays(30));

        int revoked = service.revokeOthers(USER_ID, second.session().jtid);

        assertEquals(1, revoked);
        assertNotNull(rows.get(first.session().jtid).revokedAt);
        assertTrue(rows.get(second.session().jtid).revokedAt == null);
    }

    private static final class InMemoryStore implements SessionStore {

        private final Map<String, UserSession> rows;

        private InMemoryStore(Map<String, UserSession> rows) {
            this.rows = rows;
        }

        @Override
        public Optional<UserSession> findByCurrentHash(String hash) {
            return rows.values().stream().filter(row -> hash.equals(row.currentRefreshHash)).findFirst();
        }

        @Override
        public Optional<UserSession> findByPreviousHash(String hash) {
            return rows.values().stream().filter(row -> hash.equals(row.previousRefreshHash)).findFirst();
        }

        @Override
        public List<UserSession> listActive(UUID userId, Instant now) {
            return rows.values().stream()
                    .filter(row -> userId.equals(row.userId) && row.isActive(now))
                    .toList();
        }

        @Override
        public void persist(UserSession session) {
            rows.put(session.jtid, session);
        }

        @Override
        public int revokeAllForUser(UUID userId, Instant now) {
            int count = 0;
            for (UserSession row : rows.values()) {
                if (userId.equals(row.userId) && row.revokedAt == null) {
                    row.revokedAt = now;
                    count++;
                }
            }
            return count;
        }

        @Override
        public int revokeOthers(UUID userId, String keepJtid, Instant now) {
            int count = 0;
            for (UserSession row : rows.values()) {
                if (userId.equals(row.userId) && !row.jtid.equals(keepJtid) && row.revokedAt == null) {
                    row.revokedAt = now;
                    count++;
                }
            }
            return count;
        }

        @Override
        public int revokeOwned(UUID userId, String jtid, Instant now) {
            UserSession row = rows.get(jtid);
            if (row != null && userId.equals(row.userId) && row.revokedAt == null) {
                row.revokedAt = now;
                return 1;
            }
            return 0;
        }
    }
}
