package io.tidecheck.security;

import io.tidecheck.domain.User;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.Optional;
import org.jboss.logging.Logger;

/**
 * Database-backed operator accounts. Replaces the single env-var credential that older builds
 * verified directly from configuration.
 */
@ApplicationScoped
public class UserService {

    private static final Logger LOG = Logger.getLogger(UserService.class);

    public Optional<User> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return User.find("username", username.trim()).firstResultOptional();
    }

    /** Resolves the operator when the username exists and the password matches its stored hash. */
    public Optional<User> authenticate(String username, char[] password) {
        if (password == null) {
            return Optional.empty();
        }
        return findByUsername(username)
                .filter(user -> PasswordHasher.matches(password, user.passwordHash));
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
        if (User.count("username", normalized) > 0) {
            return false;
        }
        createUser(normalized, password);
        LOG.warnf("Seeded operator '%s' with the bootstrap password; change it after first sign-in", normalized);
        return true;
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
        return createUser(username.trim(), password);
    }

    private User createUser(String username, String password) {
        User user = new User();
        user.username = username;
        user.passwordHash = PasswordHasher.hash(password.toCharArray());
        user.persist();
        return user;
    }
}
