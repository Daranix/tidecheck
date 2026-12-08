package io.tidecheck.feature.auth.application.oidc;

import io.tidecheck.feature.auth.domain.Rejected;
import java.util.UUID;
import io.tidecheck.feature.auth.application.OidcSettings;
import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jboss.logging.Logger;

/**
 * Maps an authenticated OpenID Connect identity to a local account.
 *
 * <p>Resolution order is deliberately narrow: a known {@code (issuer, subject)} link, then an
 * opt-in verified-email link, then opt-in just-in-time provisioning. Usernames are never used to
 * guess which account an assertion belongs to.
 */
@ApplicationScoped
public class OidcAccountService {

    private static final Logger LOG = Logger.getLogger(OidcAccountService.class);
    private static final int MAX_USERNAME_LENGTH = 64;
    private static final int MAX_USERNAME_ATTEMPTS = 50;

    public enum Denial {
        NOT_PROVISIONED("not_provisioned"),
        ACCOUNT_DISABLED("account_disabled");

        private final String queryValue;

        Denial(String queryValue) {
            this.queryValue = queryValue;
        }

        public String queryValue() {
            return queryValue;
        }
    }

    public static final class DeniedException extends RuntimeException {

        private final Denial denial;

        public DeniedException(Denial denial) {
            super(denial.queryValue(), null, false, false);
            this.denial = denial;
        }

        public Denial denial() {
            return denial;
        }
    }

    public record Claims(
            String issuer,
            String subject,
            String email,
            boolean emailVerified,
            String preferredUsername,
            String displayName) {
    }

    public interface Store {
        Optional<UserIdentity> findIdentity(String issuer, String subject);

        Optional<User> findUserById(UUID id);

        Optional<User> findUserByEmailIgnoreCase(String normalizedEmail);

        long countIdentitiesForUserAndIssuer(UUID userId, String issuer);

        long countUsersByUsernameIgnoreCase(String lowercaseUsername);

        void persistUser(User user);

        void persistIdentity(UserIdentity identity);
    }

    private final OidcSettings settings;
    private final Store store;

    @Inject
    public OidcAccountService(OidcSettings settings) {
        this(settings, new PanacheStore());
    }

    public OidcAccountService(OidcSettings settings, Store store) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
    }

    @Transactional
    public User resolve(Claims claims) {
        if (claims == null || isBlank(claims.subject()) || isBlank(claims.issuer())) {
            throw new DeniedException(Denial.NOT_PROVISIONED);
        }
        if (!settings.matchesIssuer(claims.issuer())) {
            LOG.warnf("Rejected identity from unexpected issuer '%s'", claims.issuer());
            throw new DeniedException(Denial.NOT_PROVISIONED);
        }

        String rawIssuer = claims.issuer().trim();
        String canonicalIssuer = stripTrailingSlashes(rawIssuer);
        var known = store.findIdentity(canonicalIssuer, claims.subject());
        if (known.isEmpty() && !canonicalIssuer.equals(rawIssuer)) {
            known = store.findIdentity(rawIssuer, claims.subject());
        }
        if (known.isPresent()) {
            UserIdentity identity = known.get();
            User user = store.findUserById(identity.userId).orElse(null);
            if (user == null) {
                LOG.warnf("Identity %s/%s points at a missing account", canonicalIssuer, claims.subject());
                throw new DeniedException(Denial.NOT_PROVISIONED);
            }
            if (user.status != User.Status.ACTIVE) {
                throw new DeniedException(Denial.ACCOUNT_DISABLED);
            }
            touch(identity, user, claims);
            return user;
        }

        if (settings.linkByEmail() && claims.emailVerified() && !isBlank(claims.email())) {
            User candidate = store.findUserByEmailIgnoreCase(normalizeEmail(claims.email())).orElse(null);
            if (candidate != null) {
                if (candidate.status != User.Status.ACTIVE) {
                    throw new DeniedException(Denial.ACCOUNT_DISABLED);
                }
                if (store.countIdentitiesForUserAndIssuer(candidate.id, canonicalIssuer) == 0) {
                    UserIdentity identity = link(candidate, canonicalIssuer, claims);
                    touch(identity, candidate, claims);
                    return candidate;
                }
            }
        }

        if (settings.jitProvision()) {
            return provision(canonicalIssuer, claims);
        }
        throw new DeniedException(Denial.NOT_PROVISIONED);
    }

    private User provision(String canonicalIssuer, Claims claims) {
        User user = new User();
        user.username = uniqueUsername(deriveUsername(claims));
        user.email = isBlank(claims.email()) ? null : claims.email().trim();
        user.displayName = isBlank(claims.displayName()) ? null : claims.displayName().trim();
        user.role = User.Role.MEMBER;
        user.status = User.Status.ACTIVE;
        user.passwordHash = null;
        store.persistUser(user);

        UserIdentity identity = link(user, canonicalIssuer, claims);
        LOG.infof("Provisioned account '%s' from identity provider %s", user.username, canonicalIssuer);
        touch(identity, user, claims);
        return user;
    }

    private UserIdentity link(User user, String canonicalIssuer, Claims claims) {
        UserIdentity identity = new UserIdentity();
        identity.userId = user.id;
        identity.issuer = canonicalIssuer;
        identity.subject = claims.subject();
        identity.email = isBlank(claims.email()) ? null : claims.email().trim();
        identity.displayName = isBlank(claims.displayName()) ? null : claims.displayName().trim();
        store.persistIdentity(identity);
        return identity;
    }

    private static void touch(UserIdentity identity, User user, Claims claims) {
        Instant now = Instant.now();
        identity.lastLoginAt = now;
        if (isBlank(identity.email) && !isBlank(claims.email())) {
            identity.email = claims.email().trim();
        }
        if (isBlank(identity.displayName) && !isBlank(claims.displayName())) {
            identity.displayName = claims.displayName().trim();
        }
        if (isBlank(user.displayName) && !isBlank(claims.displayName())) {
            user.displayName = claims.displayName().trim();
        }
        user.lastLoginAt = now;
        user.updatedAt = now;
    }

    private static String deriveUsername(Claims claims) {
        String base = firstNonBlank(
                claims.preferredUsername(),
                localPart(claims.email()),
                "sso-" + claims.subject());
        String sanitized = base.replaceAll("[^A-Za-z0-9._-]", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        if (sanitized.isBlank()) {
            sanitized = "sso-user";
        }
        return sanitized.length() > MAX_USERNAME_LENGTH
                ? sanitized.substring(0, MAX_USERNAME_LENGTH)
                : sanitized;
    }

    private String uniqueUsername(String base) {
        if (store.countUsersByUsernameIgnoreCase(base.toLowerCase(Locale.ROOT)) == 0) {
            return base;
        }
        for (int attempt = 2; attempt <= MAX_USERNAME_ATTEMPTS; attempt++) {
            String candidate = base + "-" + attempt;
            if (store.countUsersByUsernameIgnoreCase(candidate.toLowerCase(Locale.ROOT)) == 0) {
                return candidate;
            }
        }
        LOG.warnf("Unable to derive a unique username for '%s'", base);
        throw new DeniedException(Denial.NOT_PROVISIONED);
    }

    private static final class PanacheStore implements Store {
        @Override
        public Optional<UserIdentity> findIdentity(String issuer, String subject) {
            return UserIdentity.findByIssuerAndSubject(issuer, subject);
        }

        @Override
        public Optional<User> findUserById(UUID id) {
            return Optional.ofNullable(User.findById(id));
        }

        @Override
        public Optional<User> findUserByEmailIgnoreCase(String normalizedEmail) {
            return User.<User>find("lower(email) = ?1", normalizedEmail).firstResultOptional();
        }

        @Override
        public long countIdentitiesForUserAndIssuer(UUID userId, String issuer) {
            return UserIdentity.countForUserAndIssuer(userId, issuer);
        }

        @Override
        public long countUsersByUsernameIgnoreCase(String lowercaseUsername) {
            return User.count("lower(username) = ?1", lowercaseUsername);
        }

        @Override
        public void persistUser(User user) {
            user.persist();
        }

        @Override
        public void persistIdentity(UserIdentity identity) {
            identity.persist();
        }
    }

    private static String localPart(String email) {
        if (isBlank(email)) {
            return null;
        }
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email.trim();
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (!isBlank(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
