package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.domain.AuthenticatedKey;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.ApiKey;
import io.tidecheck.domain.User;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Admin-only API key lifecycle and SHA-256 token verification.
 * Plaintext secrets use the {@code tc_<prefix>_<secret>} format and are returned only once at creation.
 */
@ApplicationScoped
public class ApiKeyService {

    public static final String KEY_TOKEN_PREFIX = "tc_";
    private static final int PREFIX_RANDOM_BYTES = 4;
    private static final int SECRET_RANDOM_BYTES = 32;
    private static final int MAX_EXPIRY_DAYS = 3650;
    private static final Duration LAST_USED_THROTTLE = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    public record CreateApiKeyRequest(
            @NotBlank(message = "API key name is required")
            @Size(min = 2, max = 120, message = "API key name must be between 2 and 120 characters")
            String name,
            @Positive(message = "Expiration days must be positive")
            Integer expiresInDays,
            List<String> scopes) {
    }

    public record ApiKeyView(
            Long id,
            String name,
            String keyPrefix,
            String createdBy,
            Instant createdAt,
            Instant expiresAt,
            Instant lastUsedAt,
            Instant revokedAt,
            boolean active,
            List<String> scopes) {
    }

    public record CreatedApiKeyView(
            Long id,
            String name,
            String keyPrefix,
            String secretKey,
            String createdBy,
            Instant createdAt,
            Instant expiresAt,
            List<String> scopes) {
    }

    interface Store {
        Optional<User> findUserByUsername(String username);

        Optional<User> findUserById(Long id);

        Map<Long, String> usernamesByIds(Set<Long> userIds);

        List<ApiKey> listAll();

        List<ApiKey> listByUserId(Long userId);

        Optional<ApiKey> findById(Long id);

        Optional<ApiKey> findByKeyHash(String keyHash);

        void persist(ApiKey key);

        void touchLastUsed(Long keyId, Instant timestamp);
    }

    private final Store store;

    @Inject
    public ApiKeyService() {
        this(new PanacheStore());
    }

    ApiKeyService(Store store) {
        this.store = Objects.requireNonNull(store, "store must not be null");
    }

    public List<ApiKeyView> listAll() {
        List<ApiKey> keys = store.listAll();
        Set<Long> userIds = keys.stream().map(k -> k.userId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> usernames = userIds.isEmpty() ? Map.of() : store.usernamesByIds(userIds);
        Instant now = Instant.now();
        return keys.stream()
                .map(key -> toView(key, usernames.getOrDefault(key.userId, "admin"), now))
                .toList();
    }

    public List<ApiKeyView> listForUser(String username) {
        Optional<User> user = store.findUserByUsername(username);
        if (user.isEmpty()) {
            return List.of();
        }
        Instant now = Instant.now();
        return store.listByUserId(user.get().id).stream()
                .map(key -> toView(key, user.get().username, now))
                .toList();
    }

    @Transactional
    public CreatedApiKeyView create(String username, CreateApiKeyRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("API key name is required");
        }
        String name = request.name().trim();
        if (name.length() < 2 || name.length() > 120) {
            throw new IllegalArgumentException("API key name must be between 2 and 120 characters");
        }
        if (request.expiresInDays() != null && (request.expiresInDays() < 1 || request.expiresInDays() > MAX_EXPIRY_DAYS)) {
            throw new IllegalArgumentException("Expiration days must be between 1 and " + MAX_EXPIRY_DAYS);
        }

        User owner = store.findUserByUsername(username)
                .filter(user -> user.status == User.Status.ACTIVE)
                .orElseThrow(() -> new IllegalStateException("Active account required"));
        List<String> scopes = validateScopes(request.scopes(), owner);

        String shortPrefix = generatePrefixHex();
        String secretPart = generateSecretToken();
        String fullPrefix = KEY_TOKEN_PREFIX + shortPrefix;
        String rawKey = fullPrefix + "_" + secretPart;

        Instant now = Instant.now();
        Instant expiresAt = request.expiresInDays() == null
                ? null
                : now.plus(Duration.ofDays(request.expiresInDays()));

        ApiKey entity = new ApiKey();
        entity.userId = owner.id;
        entity.name = name;
        entity.keyPrefix = fullPrefix;
        entity.keyHash = sha256Hex(rawKey);
        entity.createdAt = now;
        entity.expiresAt = expiresAt;
        entity.scopes = scopes.toArray(String[]::new);
        store.persist(entity);

        return new CreatedApiKeyView(
                entity.id,
                entity.name,
                entity.keyPrefix,
                rawKey,
                owner.username,
                entity.createdAt,
                entity.expiresAt,
                scopes);
    }

    private static List<String> validateScopes(List<String> requested, User owner) {
        if (requested == null || requested.isEmpty()) {
            throw new IllegalArgumentException("At least one scope is required");
        }
        List<String> normalized = requested.stream()
                .map(scope -> scope == null ? "" : scope.trim())
                .filter(scope -> !scope.isEmpty())
                .distinct()
                .toList();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("At least one scope is required");
        }
        for (String value : normalized) {
            ApiScope scope = ApiScope.from(value)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown scope: " + value));
            if (scope.adminOnly() && owner.role != User.Role.ADMIN) {
                throw new IllegalArgumentException("Scope requires an administrator owner: " + value);
            }
        }
        return normalized;
    }

    @Transactional
    public boolean revoke(Long id, String actor, boolean admin) {
        if (id == null) {
            return false;
        }
        Optional<ApiKey> found = store.findById(id);
        if (found.isEmpty()) {
            return false;
        }
        ApiKey key = found.get();
        if (!admin) {
            Optional<User> owner = store.findUserByUsername(actor);
            if (owner.isEmpty() || !Objects.equals(owner.get().id, key.userId)) {
                return false;
            }
        }
        if (key.revokedAt == null) {
            key.revokedAt = Instant.now();
        }
        return true;
    }

    @Transactional
    public boolean revoke(Long id) {
        return revoke(id, null, true);
    }

    /**
     * Authenticates a raw {@code tc_...} API key. Only non-revoked, unexpired keys owned by
     * an {@code ACTIVE} {@code ADMIN} user succeed.
     */
    public Optional<AuthenticatedKey> authenticate(String rawKey) {
        if (!isApiKeyFormat(rawKey)) {
            return Optional.empty();
        }
        String trimmed = rawKey.trim();
        String hash = sha256Hex(trimmed);
        Optional<ApiKey> candidate = store.findByKeyHash(hash);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        ApiKey key = candidate.get();
        Instant now = Instant.now();
        if (key.revokedAt != null || (key.expiresAt != null && !key.expiresAt.isAfter(now))) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(
                hash.getBytes(StandardCharsets.US_ASCII),
                key.keyHash.getBytes(StandardCharsets.US_ASCII))) {
            return Optional.empty();
        }
        Optional<User> owner = key.userId == null
                ? Optional.empty()
                : store.findUserById(key.userId)
                        .filter(user -> user.status == User.Status.ACTIVE);
        if (owner.isEmpty()) {
            return Optional.empty();
        }
        if (key.id != null && (key.lastUsedAt == null || key.lastUsedAt.isBefore(now.minus(LAST_USED_THROTTLE)))) {
            try {
                store.touchLastUsed(key.id, now);
            } catch (RuntimeException ignored) {
                // Tracking lastUsedAt must never break API key authentication.
            }
        }
        return Optional.of(new AuthenticatedKey(owner.get(), Set.of(key.scopes)));
    }

    public static boolean isApiKeyFormat(String token) {
        if (token == null) {
            return false;
        }
        String trimmed = token.trim();
        return trimmed.startsWith(KEY_TOKEN_PREFIX) && trimmed.length() > KEY_TOKEN_PREFIX.length() + 10;
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest unavailable", exception);
        }
    }

    private static ApiKeyView toView(ApiKey key, String createdBy, Instant now) {
        boolean active = key.revokedAt == null && (key.expiresAt == null || key.expiresAt.isAfter(now));
        return new ApiKeyView(
                key.id,
                key.name,
                key.keyPrefix,
                createdBy,
                key.createdAt,
                key.expiresAt,
                key.lastUsedAt,
                key.revokedAt,
                active,
                key.scopes == null ? List.of() : List.of(key.scopes));
    }

    private static String generatePrefixHex() {
        byte[] buf = new byte[PREFIX_RANDOM_BYTES];
        RANDOM.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }

    private static String generateSecretToken() {
        byte[] buf = new byte[SECRET_RANDOM_BYTES];
        RANDOM.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    private static final class PanacheStore implements Store {

        @Override
        public Optional<User> findUserByUsername(String username) {
            if (username == null || username.isBlank()) {
                return Optional.empty();
            }
            return User.<User>find("username", username.trim()).firstResultOptional();
        }

        @Override
        public Optional<User> findUserById(Long id) {
            return Optional.ofNullable(User.findById(id));
        }

        @Override
        public Map<Long, String> usernamesByIds(Set<Long> userIds) {
            return User.<User>list("id in ?1", userIds).stream()
                    .collect(Collectors.toMap(u -> u.id, u -> u.username, (a, b) -> a));
        }

        @Override
        public List<ApiKey> listAll() {
            return ApiKey.findAll(Sort.by("id").descending()).list();
        }

        @Override
        public List<ApiKey> listByUserId(Long userId) {
            return ApiKey.list("userId = ?1 order by createdAt desc", userId);
        }

        @Override
        public Optional<ApiKey> findById(Long id) {
            return Optional.ofNullable(ApiKey.findById(id));
        }

        @Override
        public Optional<ApiKey> findByKeyHash(String keyHash) {
            return ApiKey.<ApiKey>find("keyHash", keyHash).firstResultOptional();
        }

        @Override
        public void persist(ApiKey key) {
            key.persist();
        }

        @Override
        public void touchLastUsed(Long keyId, Instant timestamp) {
            QuarkusTransaction.requiringNew().run(() -> {
                ApiKey persisted = ApiKey.findById(keyId);
                if (persisted != null) {
                    persisted.lastUsedAt = timestamp;
                }
            });
        }
    }
}
