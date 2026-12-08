package io.tidecheck.feature.auth.application.oidc;

import io.tidecheck.feature.auth.ports.out.OidcAccountStore;
import io.tidecheck.feature.auth.domain.OidcClaims;
import io.tidecheck.feature.auth.domain.OidcDeniedException;
import io.tidecheck.feature.auth.domain.OidcDenial;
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


    private final OidcSettings settings;
    private final OidcAccountStore OidcAccountStore;

    @Inject
    public OidcAccountService(OidcSettings settings) {
        this(settings, new PanacheStore());
    }

    public OidcAccountService(OidcSettings settings, OidcAccountStore OidcAccountStore) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.OidcAccountStore = Objects.requireNonNull(OidcAccountStore, "OidcAccountStore must not be null");
    }

    @Transactional
    public User resolve(OidcClaims OidcClaims) {
        if (OidcClaims == null || isBlank(OidcClaims.subject()) || isBlank(OidcClaims.issuer())) {
            throw new OidcDeniedException(OidcDenial.NOT_PROVISIONED);
        }
        if (!settings.matchesIssuer(OidcClaims.issuer())) {
            LOG.warnf("Rejected identity from unexpected issuer '%s'", OidcClaims.issuer());
            throw new OidcDeniedException(OidcDenial.NOT_PROVISIONED);
        }

        String rawIssuer = OidcClaims.issuer().trim();
        String canonicalIssuer = stripTrailingSlashes(rawIssuer);
        var known = OidcAccountStore.findIdentity(canonicalIssuer, OidcClaims.subject());
        if (known.isEmpty() && !canonicalIssuer.equals(rawIssuer)) {
            known = OidcAccountStore.findIdentity(rawIssuer, OidcClaims.subject());
        }
        if (known.isPresent()) {
            UserIdentity identity = known.get();
            User user = OidcAccountStore.findUserById(identity.userId).orElse(null);
            if (user == null) {
                LOG.warnf("Identity %s/%s points at a missing account", canonicalIssuer, OidcClaims.subject());
                throw new OidcDeniedException(OidcDenial.NOT_PROVISIONED);
            }
            if (user.status != User.Status.ACTIVE) {
                throw new OidcDeniedException(OidcDenial.ACCOUNT_DISABLED);
            }
            touch(identity, user, OidcClaims);
            return user;
        }

        if (settings.linkByEmail() && OidcClaims.emailVerified() && !isBlank(OidcClaims.email())) {
            User candidate = OidcAccountStore.findUserByEmailIgnoreCase(normalizeEmail(OidcClaims.email())).orElse(null);
            if (candidate != null) {
                if (candidate.status != User.Status.ACTIVE) {
                    throw new OidcDeniedException(OidcDenial.ACCOUNT_DISABLED);
                }
                if (OidcAccountStore.countIdentitiesForUserAndIssuer(candidate.id, canonicalIssuer) == 0) {
                    UserIdentity identity = link(candidate, canonicalIssuer, OidcClaims);
                    touch(identity, candidate, OidcClaims);
                    return candidate;
                }
            }
        }

        if (settings.jitProvision()) {
            return provision(canonicalIssuer, OidcClaims);
        }
        throw new OidcDeniedException(OidcDenial.NOT_PROVISIONED);
    }

    private User provision(String canonicalIssuer, OidcClaims OidcClaims) {
        User user = new User();
        user.username = uniqueUsername(deriveUsername(OidcClaims));
        user.email = isBlank(OidcClaims.email()) ? null : OidcClaims.email().trim();
        user.displayName = isBlank(OidcClaims.displayName()) ? null : OidcClaims.displayName().trim();
        user.role = User.Role.MEMBER;
        user.status = User.Status.ACTIVE;
        user.passwordHash = null;
        OidcAccountStore.persistUser(user);

        UserIdentity identity = link(user, canonicalIssuer, OidcClaims);
        LOG.infof("Provisioned account '%s' from identity provider %s", user.username, canonicalIssuer);
        touch(identity, user, OidcClaims);
        return user;
    }

    private UserIdentity link(User user, String canonicalIssuer, OidcClaims OidcClaims) {
        UserIdentity identity = new UserIdentity();
        identity.userId = user.id;
        identity.issuer = canonicalIssuer;
        identity.subject = OidcClaims.subject();
        identity.email = isBlank(OidcClaims.email()) ? null : OidcClaims.email().trim();
        identity.displayName = isBlank(OidcClaims.displayName()) ? null : OidcClaims.displayName().trim();
        OidcAccountStore.persistIdentity(identity);
        return identity;
    }

    private static void touch(UserIdentity identity, User user, OidcClaims OidcClaims) {
        Instant now = Instant.now();
        identity.lastLoginAt = now;
        if (isBlank(identity.email) && !isBlank(OidcClaims.email())) {
            identity.email = OidcClaims.email().trim();
        }
        if (isBlank(identity.displayName) && !isBlank(OidcClaims.displayName())) {
            identity.displayName = OidcClaims.displayName().trim();
        }
        if (isBlank(user.displayName) && !isBlank(OidcClaims.displayName())) {
            user.displayName = OidcClaims.displayName().trim();
        }
        user.lastLoginAt = now;
        user.updatedAt = now;
    }

    private static String deriveUsername(OidcClaims OidcClaims) {
        String base = firstNonBlank(
                OidcClaims.preferredUsername(),
                localPart(OidcClaims.email()),
                "sso-" + OidcClaims.subject());
        String sanitized = base.replaceAll("[^A-Za-z0-9._-]", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        if (sanitized.isBlank()) {
            sanitized = "sso-user";
        }
        return sanitized.length() > MAX_USERNAME_LENGTH
                ? sanitized.substring(0, MAX_USERNAME_LENGTH)
                : sanitized;
    }

    private String uniqueUsername(String base) {
        if (OidcAccountStore.countUsersByUsernameIgnoreCase(base.toLowerCase(Locale.ROOT)) == 0) {
            return base;
        }
        for (int attempt = 2; attempt <= MAX_USERNAME_ATTEMPTS; attempt++) {
            String candidate = base + "-" + attempt;
            if (OidcAccountStore.countUsersByUsernameIgnoreCase(candidate.toLowerCase(Locale.ROOT)) == 0) {
                return candidate;
            }
        }
        LOG.warnf("Unable to derive a unique username for '%s'", base);
        throw new OidcDeniedException(OidcDenial.NOT_PROVISIONED);
    }

    private static final class PanacheStore implements OidcAccountStore {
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
