package io.tidecheck.feature.auth.ports.out;

import io.tidecheck.domain.UserSession;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Outbound port for refresh-token families. */
public interface SessionStore {

    Optional<UserSession> findByCurrentHash(String hash);

    Optional<UserSession> findByPreviousHash(String hash);

    List<UserSession> listActive(UUID userId, Instant now);

    void persist(UserSession session);

    int revokeAllForUser(UUID userId, Instant now);

    int revokeOthers(UUID userId, String keepJtid, Instant now);

    int revokeOwned(UUID userId, String jtid, Instant now);
}
