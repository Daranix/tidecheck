package io.tidecheck.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.ApiKey;
import io.tidecheck.domain.User;
import io.tidecheck.security.ApiKeyService.ApiKeyView;
import io.tidecheck.security.ApiKeyService.CreateApiKeyRequest;
import io.tidecheck.security.ApiKeyService.CreatedApiKeyView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApiKeyServiceTest {

    private InMemoryStore store;
    private ApiKeyService service;
    private User adminUser;
    private User memberUser;

    @BeforeEach
    void setUp() {
        store = new InMemoryStore();
        service = new ApiKeyService(store);

        adminUser = new User();
        adminUser.id = 1L;
        adminUser.username = "admin";
        adminUser.role = User.Role.ADMIN;
        adminUser.status = User.Status.ACTIVE;
        store.users.put(adminUser.id, adminUser);

        memberUser = new User();
        memberUser.id = 2L;
        memberUser.username = "ada";
        memberUser.role = User.Role.MEMBER;
        memberUser.status = User.Status.ACTIVE;
        store.users.put(memberUser.id, memberUser);
    }

    @Test
    void createsHashedKeyAndAuthenticatesActiveAdmin() {
        CreatedApiKeyView created = service.create("admin", new CreateApiKeyRequest("Claude Desktop", 30));

        assertNotNull(created.id());
        assertTrue(created.secretKey().startsWith("tc_"));
        assertTrue(created.secretKey().startsWith(created.keyPrefix() + "_"));
        assertNotNull(created.expiresAt());
        assertEquals("admin", created.createdBy());

        ApiKey persisted = store.keys.get(created.id());
        assertNotNull(persisted);
        assertNotEquals(created.secretKey(), persisted.keyHash);
        assertEquals(64, persisted.keyHash.length());

        Optional<User> authenticated = service.authenticate(created.secretKey());
        assertTrue(authenticated.isPresent());
        assertEquals("admin", authenticated.get().username);
        assertNotNull(persisted.lastUsedAt);

        List<ApiKeyView> list = service.listAll();
        assertEquals(1, list.size());
        assertEquals("Claude Desktop", list.getFirst().name());
        assertTrue(list.getFirst().active());
    }

    @Test
    void rejectsNonAdminOwnersDisabledUsersExpiredAndRevokedKeys() {
        assertThrows(IllegalStateException.class,
                () -> service.create("ada", new CreateApiKeyRequest("Member Key", null)));

        CreatedApiKeyView created = service.create("admin", new CreateApiKeyRequest("CI MCP", null));
        assertTrue(service.authenticate(created.secretKey()).isPresent());

        // Demoting owner invalidates key
        adminUser.role = User.Role.MEMBER;
        assertFalse(service.authenticate(created.secretKey()).isPresent());
        adminUser.role = User.Role.ADMIN;

        // Disabling owner invalidates key
        adminUser.status = User.Status.DISABLED;
        assertFalse(service.authenticate(created.secretKey()).isPresent());
        adminUser.status = User.Status.ACTIVE;

        // Expired key is rejected
        store.keys.get(created.id()).expiresAt = Instant.now().minusSeconds(5);
        assertFalse(service.authenticate(created.secretKey()).isPresent());
        store.keys.get(created.id()).expiresAt = null;

        // Revoking key invalidates it
        assertTrue(service.revoke(created.id()));
        assertFalse(service.authenticate(created.secretKey()).isPresent());
        assertFalse(service.listAll().getFirst().active());
        assertFalse(service.revoke(9999L));
    }

    @Test
    void rejectsMalformedTokens() {
        assertFalse(service.authenticate(null).isPresent());
        assertFalse(service.authenticate("").isPresent());
        assertFalse(service.authenticate("not-a-tc-key").isPresent());
        assertFalse(service.authenticate("tc_short").isPresent());
    }

    private static final class InMemoryStore implements ApiKeyService.Store {
        private final AtomicLong seq = new AtomicLong(1);
        private final Map<Long, User> users = new HashMap<>();
        private final Map<Long, ApiKey> keys = new HashMap<>();

        @Override
        public Optional<User> findUserByUsername(String username) {
            return users.values().stream()
                    .filter(u -> u.username.equals(username))
                    .findFirst();
        }

        @Override
        public Optional<User> findUserById(Long id) {
            return Optional.ofNullable(users.get(id));
        }

        @Override
        public Map<Long, String> usernamesByIds(Set<Long> userIds) {
            return userIds.stream()
                    .filter(users::containsKey)
                    .collect(Collectors.toMap(id -> id, id -> users.get(id).username));
        }

        @Override
        public List<ApiKey> listAll() {
            List<ApiKey> list = new ArrayList<>(keys.values());
            list.sort(Comparator.comparing((ApiKey k) -> k.id).reversed());
            return list;
        }

        @Override
        public Optional<ApiKey> findById(Long id) {
            return Optional.ofNullable(keys.get(id));
        }

        @Override
        public Optional<ApiKey> findByKeyHash(String keyHash) {
            return keys.values().stream()
                    .filter(k -> keyHash.equals(k.keyHash))
                    .findFirst();
        }

        @Override
        public void persist(ApiKey key) {
            if (key.id == null) {
                key.id = seq.getAndIncrement();
            }
            keys.put(key.id, key);
        }

        @Override
        public void touchLastUsed(Long keyId, Instant timestamp) {
            ApiKey key = keys.get(keyId);
            if (key != null) {
                key.lastUsedAt = timestamp;
            }
        }
    }
}
