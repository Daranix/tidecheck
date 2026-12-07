package io.tidecheck.feature.auth.application;

import java.util.UUID;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jboss.logging.Logger;

/**
 * Database-backed operator accounts: authentication, self-service password changes, session
 * resolution and the administrator-facing account lifecycle.
 *
 * <p>Guards live here, not in the resource, so they also hold for any future caller: the last
 * active administrator can never disappear, nobody can change their own role or status, and a
 * security-relevant change always bumps {@link User#sessionEpoch}.
 */
@ApplicationScoped
public class UserService {

    private static final Logger LOG = Logger.getLogger(UserService.class);
    private static final int MAX_DISPLAY_NAME_LENGTH = 128;
    private static final int MAX_EMAIL_LENGTH = 320;
    private static final Pattern SIMPLE_EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    /** Domain rejection carrying the HTTP family the resource should answer with. */
    public static final class Rejected extends RuntimeException {

        public enum Kind {
            NOT_FOUND,
            CONFLICT,
            POLICY,
            INVALID
        }

        private final Kind kind;

        public Rejected(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }

        public Kind kind() {
            return kind;
        }
    }

    public record UserView(
            UUID id,
            String username,
            String displayName,
            String email,
            User.Role role,
            User.Status status,
            boolean hasPassword,
            List<String> authSources,
            Instant lastLoginAt,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record RegisterUser(
            @NotBlank(message = "Username is required") @Size(max = 128) String username,
            @Size(max = 128) String displayName,
            @Email(message = "Email is not valid") @Size(max = 320) String email,
            User.Role role,
            @NotNull(message = "Password is required") char[] password) {

        public RegisterUser(String username, String email, User.Role role, char[] password) {
            this(username, null, email, role, password);
        }
    }

    public record UpdateUser(
            String username,
            @Size(max = 128) String displayName,
            @Email(message = "Email is not valid") @Size(max = 320) String email,
            User.Role role,
            User.Status status) {

        public UpdateUser(String username, String email, User.Role role, User.Status status) {
            this(username, null, email, role, status);
        }
    }

    interface Store {
        Optional<User> findByUsername(String username);

        Optional<User> findById(UUID id);

        long countByUsername(String username);

        long countByUsernameIgnoreCase(String lowercaseUsername);

        long countByEmailIgnoreCase(String lowercaseEmail, UUID exceptId);

        long countActiveAdministrators();

        PageResult listUsers(String filterLowercase, int pageIndexZeroBased, int size);

        List<UserIdentity> listIdentitiesForUsers(List<UUID> userIds);

        void persistUser(User user);

        void deleteUserAndIdentities(User user);
    }

    record PageResult(List<User> items, long totalItems) {
    }

    private final Store store;

    @Inject
    public UserService() {
        this(new PanacheStore());
    }

    UserService(Store store) {
        this.store = Objects.requireNonNull(store, "store must not be null");
    }

    public Optional<User> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return store.findByUsername(username.trim());
    }

    public Optional<User> findById(UUID id) {
        return id == null ? Optional.empty() : store.findById(id);
    }

    public Optional<User.Role> roleOf(String username) {
        return findByUsername(username).map(user -> user.role);
    }

    /** Resolves the operator when the account is active, has a local password and the hash matches. */
    public Optional<User> authenticate(String username, char[] password) {
        if (password == null) {
            return Optional.empty();
        }
        return findByUsername(username)
                .filter(user -> user.status == User.Status.ACTIVE)
                .filter(User::hasPassword)
                .filter(user -> PasswordHasher.matches(password, user.passwordHash));
    }

    /**
     * Resolves the account behind a session token. A mismatch in the revocation epoch, a
     * disabled account and a deleted account all fail the same way.
     */
    public Optional<User> forSession(String username, int sessionEpoch) {
        return findByUsername(username)
                .filter(user -> user.status == User.Status.ACTIVE)
                .filter(user -> user.sessionEpoch == sessionEpoch);
    }

    @Transactional
    public void recordLogin(String username) {
        findByUsername(username).ifPresent(user -> {
            user.lastLoginAt = Instant.now();
            user.updatedAt = Instant.now();
        });
    }

    /**
     * Creates the bootstrap operator when no row exists for it. Existing rows are never touched,
     * so a password changed after the first start survives restarts.
     */
    @Transactional
    public boolean ensureBootstrapUser(String username, String password) {
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("tidecheck.auth.bootstrap.username must not be blank");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalStateException("tidecheck.auth.bootstrap.password must not be blank");
        }
        String normalized = username.trim();
        if (store.countByUsername(normalized) > 0) {
            return false;
        }
        User user = new User();
        user.username = normalized;
        user.passwordHash = PasswordHasher.hash(password.toCharArray());
        user.role = User.Role.ADMIN;
        store.persistUser(user);
        LOG.warnf("Seeded administrator '%s' with the bootstrap password; change it after first sign-in", normalized);
        return true;
    }

    /** Creates a default {@link User.Role#MEMBER} local account. */
    @Transactional
    public User createUser(String username, String password) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Password is required");
        }
        String normalized = username.trim();
        if (store.countByUsernameIgnoreCase(normalized.toLowerCase(Locale.ROOT)) > 0) {
            throw new Rejected(Rejected.Kind.CONFLICT, "username already exists");
        }
        User user = new User();
        user.username = normalized;
        user.passwordHash = PasswordHasher.hash(password.toCharArray());
        user.role = User.Role.MEMBER;
        user.status = User.Status.ACTIVE;
        store.persistUser(user);
        return user;
    }

    /** Creates a new operator, or resets the password of an existing one. */
    @Transactional
    public User upsertPassword(String username, String password) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Password is required");
        }
        Optional<User> existing = findByUsername(username);
        if (existing.isPresent()) {
            User user = existing.get();
            user.rotatePassword(PasswordHasher.hash(password.toCharArray()));
            return user;
        }
        User user = new User();
        user.username = username.trim();
        user.passwordHash = PasswordHasher.hash(password.toCharArray());
        user.role = User.Role.MEMBER;
        store.persistUser(user);
        return user;
    }

    // ------------------------------------------------------------------ administration

    public PageView<UserView> list(String query, Integer page, Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        String filter = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        PageResult result = store.listUsers(filter, resolvedPage - 1, resolvedSize);
        Map<UUID, Set<String>> sources = authSourcesFor(result.items());
        List<UserView> items = result.items().stream()
                .map(user -> toView(user, sources.getOrDefault(user.id, Set.of())))
                .toList();
        return PageView.of(items, result.totalItems(), resolvedPage, resolvedSize);
    }

    @Transactional
    public UserView create(RegisterUser request) {
        if (request == null || request.username() == null || request.username().isBlank()) {
            throw new Rejected(Rejected.Kind.POLICY, "username is required");
        }
        String username = request.username().trim();
        if (store.countByUsernameIgnoreCase(username.toLowerCase(Locale.ROOT)) > 0) {
            throw new Rejected(Rejected.Kind.CONFLICT, "username already exists");
        }
        String displayName = normalizeDisplayName(request.displayName());
        String email = normalizeAndValidateEmail(request.email());
        requireUniqueEmail(email, null);
        PasswordPolicy.validate(request.password(), username, null)
                .ifPresent(reason -> {
                    throw new Rejected(Rejected.Kind.POLICY, reason);
                });

        User user = new User();
        user.username = username;
        user.displayName = displayName;
        user.email = email;
        user.role = request.role() == null ? User.Role.MEMBER : request.role();
        user.status = User.Status.ACTIVE;
        user.passwordHash = PasswordHasher.hash(request.password());
        store.persistUser(user);
        return toView(user, Set.of("LOCAL"));
    }

    @Transactional
    public UserView update(UUID id, UpdateUser request, String actor) {
        User user = requireUser(id);
        if (request == null) {
            throw new Rejected(Rejected.Kind.POLICY, "invalid request");
        }
        if (request.username() != null && !request.username().trim().equals(user.username)) {
            throw new Rejected(Rejected.Kind.POLICY, "username is immutable");
        }
        boolean self = user.username.equals(actor);
        boolean roleChange = request.role() != null && request.role() != user.role;
        boolean statusChange = request.status() != null && request.status() != user.status;
        if (self && (roleChange || statusChange)) {
            throw new Rejected(Rejected.Kind.CONFLICT, "cannot modify your own account");
        }
        boolean losesAdministration = user.role == User.Role.ADMIN
                && user.status == User.Status.ACTIVE
                && ((roleChange && request.role() != User.Role.ADMIN)
                        || (statusChange && request.status() != User.Status.ACTIVE));
        if (losesAdministration && activeAdministrators() <= 1) {
            throw new Rejected(Rejected.Kind.CONFLICT, "last administrator");
        }

        if (request.displayName() != null) {
            user.displayName = normalizeDisplayName(request.displayName());
        }
        if (request.email() != null) {
            String email = normalizeAndValidateEmail(request.email());
            requireUniqueEmail(email, user.id);
            user.email = email;
        }
        if (roleChange) {
            user.role = request.role();
        }
        if (statusChange) {
            user.status = request.status();
        }
        if (roleChange || statusChange) {
            user.touchSecurity();
        } else {
            user.updatedAt = Instant.now();
        }
        return toView(user, authSourcesFor(List.of(user)).getOrDefault(user.id, Set.of()));
    }

    @Transactional
    public void delete(UUID id, String actor) {
        User user = requireUser(id);
        if (user.username.equals(actor)) {
            throw new Rejected(Rejected.Kind.CONFLICT, "cannot delete your own account");
        }
        if (user.role == User.Role.ADMIN && user.status == User.Status.ACTIVE && activeAdministrators() <= 1) {
            throw new Rejected(Rejected.Kind.CONFLICT, "last administrator");
        }
        store.deleteUserAndIdentities(user);
    }

    @Transactional
    public void resetPassword(UUID id, char[] password, String actor) {
        User user = requireUser(id);
        if (user.username.equals(actor)) {
            throw new Rejected(Rejected.Kind.CONFLICT, "cannot reset your own password here");
        }
        PasswordPolicy.validate(password, user.username, user.passwordHash)
                .ifPresent(reason -> {
                    throw new Rejected(Rejected.Kind.POLICY, reason);
                });
        user.rotatePassword(PasswordHasher.hash(password));
    }

    /** Updates the caller's own display name and email without revoking sessions. */
    @Transactional
    public User updateOwnProfile(String username, String displayName, String email) {
        User user = requireUser(username);
        String normalizedDisplayName = normalizeDisplayName(displayName);
        String normalizedEmail = normalizeAndValidateEmail(email);
        requireUniqueEmail(normalizedEmail, user.id);
        user.displayName = normalizedDisplayName;
        user.email = normalizedEmail;
        user.updatedAt = Instant.now();
        return user;
    }

    /** Changes the caller's own password; the caller keeps the session by minting a new token. */
    @Transactional
    public User changeOwnPassword(String username, char[] currentPassword, char[] newPassword) {
        User user = requireUser(username);
        if (!user.hasPassword()) {
            throw new Rejected(Rejected.Kind.CONFLICT, "account has no local password");
        }
        if (currentPassword == null || !PasswordHasher.matches(currentPassword, user.passwordHash)) {
            throw new Rejected(Rejected.Kind.INVALID, "invalid credentials");
        }
        PasswordPolicy.validate(newPassword, user.username, user.passwordHash)
                .ifPresent(reason -> {
                    throw new Rejected(Rejected.Kind.POLICY, reason);
                });
        user.rotatePassword(PasswordHasher.hash(newPassword));
        return user;
    }

    // ------------------------------------------------------------------ helpers

    private User requireUser(UUID id) {
        return findById(id).orElseThrow(() -> new Rejected(Rejected.Kind.NOT_FOUND, "user not found"));
    }

    private User requireUser(String username) {
        return findByUsername(username)
                .orElseThrow(() -> new Rejected(Rejected.Kind.NOT_FOUND, "user not found"));
    }

    private long activeAdministrators() {
        return store.countActiveAdministrators();
    }

    private void requireUniqueEmail(String email, UUID exceptId) {
        if (email == null) {
            return;
        }
        String normalized = email.toLowerCase(Locale.ROOT);
        if (store.countByEmailIgnoreCase(normalized, exceptId) > 0) {
            throw new Rejected(Rejected.Kind.CONFLICT, "email already in use");
        }
    }

    private static String normalizeDisplayName(String displayName) {
        if (displayName == null) {
            return null;
        }
        String trimmed = displayName.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_DISPLAY_NAME_LENGTH) {
            throw new Rejected(Rejected.Kind.POLICY, "display name is too long");
        }
        return trimmed;
    }

    private static String normalizeAndValidateEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_EMAIL_LENGTH || !SIMPLE_EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new Rejected(Rejected.Kind.POLICY, "email is not valid");
        }
        return trimmed;
    }

    private Map<UUID, Set<String>> authSourcesFor(List<User> users) {
        Map<UUID, Set<String>> sources = new HashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (User user : users) {
            Set<String> userSources = new LinkedHashSet<>();
            if (user.hasPassword()) {
                userSources.add("LOCAL");
            }
            sources.put(user.id, userSources);
            ids.add(user.id);
        }
        for (UserIdentity identity : store.listIdentitiesForUsers(ids)) {
            sources.computeIfAbsent(identity.userId, key -> new LinkedHashSet<>()).add("OIDC");
        }
        return sources;
    }

    private static UserView toView(User user, Set<String> authSources) {
        return new UserView(
                user.id,
                user.username,
                user.displayName,
                user.email,
                user.role,
                user.status,
                user.hasPassword(),
                List.copyOf(authSources),
                user.lastLoginAt,
                user.createdAt,
                user.updatedAt);
    }

    private static final class PanacheStore implements Store {
        @Override
        public Optional<User> findByUsername(String username) {
            return User.<User>find("username", username).firstResultOptional();
        }

        @Override
        public Optional<User> findById(UUID id) {
            return Optional.ofNullable(User.findById(id));
        }

        @Override
        public long countByUsername(String username) {
            return User.count("username", username);
        }

        @Override
        public long countByUsernameIgnoreCase(String lowercaseUsername) {
            return User.count("lower(username) = ?1", lowercaseUsername);
        }

        @Override
        public long countByEmailIgnoreCase(String lowercaseEmail, UUID exceptId) {
            return exceptId == null
                    ? User.count("lower(email) = ?1", lowercaseEmail)
                    : User.count("lower(email) = ?1 and id <> ?2", lowercaseEmail, exceptId);
        }

        @Override
        public long countActiveAdministrators() {
            return User.count("role = ?1 and status = ?2", User.Role.ADMIN, User.Status.ACTIVE);
        }

        @Override
        public PageResult listUsers(String filterLowercase, int pageIndexZeroBased, int size) {
            var panacheQuery = filterLowercase.isEmpty()
                    ? User.findAll(Sort.by("username"))
                    : User.find(
                            "lower(username) like ?1 or lower(displayName) like ?1 or lower(email) like ?1",
                            Sort.by("username"),
                            "%" + filterLowercase + "%");
            long totalItems = panacheQuery.count();
            List<User> items = panacheQuery.page(Page.of(pageIndexZeroBased, size)).list();
            return new PageResult(items, totalItems);
        }

        @Override
        public List<UserIdentity> listIdentitiesForUsers(List<UUID> userIds) {
            return UserIdentity.listForUsers(userIds);
        }

        @Override
        public void persistUser(User user) {
            user.persist();
        }

        @Override
        public void deleteUserAndIdentities(User user) {
            UserIdentity.delete("userId", user.id);
            user.delete();
        }
    }
}
