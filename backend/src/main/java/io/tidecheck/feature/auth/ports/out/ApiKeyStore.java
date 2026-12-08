package io.tidecheck.feature.auth.ports.out;

import io.tidecheck.domain.ApiKey;
import io.tidecheck.domain.User;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Outbound port for API key persistence. */
public interface ApiKeyStore {

    Optional<User> findUserByUsername(String username);

    Optional<User> findUserById(UUID id);

    Map<UUID, String> usernamesByIds(Set<UUID> userIds);

    List<ApiKey> listAll();

    List<ApiKey> listByUserId(UUID userId);

    Optional<ApiKey> findById(UUID id);

    Optional<ApiKey> findByKeyHash(String keyHash);

    void persist(ApiKey key);

    void touchLastUsed(UUID keyId, Instant timestamp);
}
