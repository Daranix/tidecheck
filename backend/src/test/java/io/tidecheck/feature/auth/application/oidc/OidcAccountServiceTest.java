package io.tidecheck.feature.auth.application.oidc;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import io.tidecheck.feature.auth.application.oidc.OidcAccountService;
import io.tidecheck.feature.auth.application.OidcSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OidcAccountServiceTest {

    private static final String ISSUER = "https://idp.example.test/realms/tidecheck";

    private InMemoryAccountStore store;

    @BeforeEach
    void setUp() {
        store = new InMemoryAccountStore();
    }

    private OidcAccountService service(boolean jitProvision, boolean linkByEmail) {
        OidcSettings settings = new OidcSettings(
                true, ISSUER, "tidecheck", "secret", "Company SSO", jitProvision, linkByEmail);
        return new OidcAccountService(settings, store);
    }

    @Test
    void returningKnownIdentityResolvesExistingAccountWithoutCreatingDuplicate() {
        User existing = store.addUser("ada", "ada@acme.test", User.Role.ADMIN, User.Status.ACTIVE, "hash");
        store.addIdentity(existing.id, ISSUER, "sub-1");

        User resolved = service(true, false).resolve(new OidcAccountService.Claims(
                ISSUER + "/", "sub-1", "ada@acme.test", true, "ada", "Ada Lovelace"));

        assertEquals(existing.id, resolved.id);
        assertEquals(1, store.users.size());
        assertEquals(1, store.identities.size());
        assertTrue(resolved.lastLoginAt != null);
    }

    @Test
    void verifiedEmailLinksLocalAccountWhenFlagEnabled() {
        User existing = store.addUser("local-ada", "Ada@Acme.Test", User.Role.MEMBER, User.Status.ACTIVE, "hash");

        User resolved = service(false, true).resolve(new OidcAccountService.Claims(
                ISSUER, "sub-new", "ada@acme.test", true, "different-name", "Ada"));

        assertEquals(existing.id, resolved.id);
        assertEquals(1, store.users.size());
        assertEquals(1, store.identities.size());
        assertEquals("sub-new", store.identities.getFirst().subject);
    }

    @Test
    void unverifiedEmailDoesNotLinkEvenWhenFlagEnabled() {
        store.addUser("ada", "ada@acme.test", User.Role.MEMBER, User.Status.ACTIVE, "hash");

        OidcAccountService.DeniedException denied = assertThrows(
                OidcAccountService.DeniedException.class,
                () -> service(false, true).resolve(new OidcAccountService.Claims(
                        ISSUER, "sub-new", "ada@acme.test", false, "ada", "Ada")));

        assertEquals(OidcAccountService.Denial.NOT_PROVISIONED, denied.denial());
        assertTrue(store.identities.isEmpty());
    }

    @Test
    void verifiedEmailIsIgnoredWhenLinkByEmailIsDisabled() {
        User existing = store.addUser("ada", "ada@acme.test", User.Role.MEMBER, User.Status.ACTIVE, "hash");

        User provisioned = service(true, false).resolve(new OidcAccountService.Claims(
                ISSUER, "sub-new", "ada@acme.test", true, "ada", "Ada"));

        assertEquals("ada-2", provisioned.username);
        assertEquals(2, store.users.size());
        assertTrue(existing.id != provisioned.id);
    }

    @Test
    void jitProvisioningCreatesMemberWithNullPasswordAndUniqueSanitizedUsername() {
        store.addUser("ada", "other@acme.test", User.Role.ADMIN, User.Status.ACTIVE, "hash");

        User first = service(true, false).resolve(new OidcAccountService.Claims(
                ISSUER, "sub-10", "ada.byron@acme.test", true, "ada!", "Ada"));
        User second = service(true, false).resolve(new OidcAccountService.Claims(
                ISSUER, "sub-11", "grace@acme.test", true, null, "Grace"));

        assertEquals("ada-2", first.username);
        assertEquals(User.Role.MEMBER, first.role);
        assertEquals(User.Status.ACTIVE, first.status);
        assertNull(first.passwordHash);
        assertEquals("grace", second.username);
        assertNull(second.passwordHash);
        assertEquals(2, store.identities.size());
    }

    @Test
    void jitDisabledDeniesUnknownIdentity() {
        OidcAccountService.DeniedException denied = assertThrows(
                OidcAccountService.DeniedException.class,
                () -> service(false, false).resolve(new OidcAccountService.Claims(
                        ISSUER, "sub-unknown", "new@acme.test", true, "newbie", "Newbie")));

        assertEquals(OidcAccountService.Denial.NOT_PROVISIONED, denied.denial());
        assertEquals("not_provisioned", denied.denial().queryValue());
        assertTrue(store.users.isEmpty());
    }

    @Test
    void disabledLocalAccountIsDeniedForKnownIdentity() {
        User disabled = store.addUser("ada", "ada@acme.test", User.Role.MEMBER, User.Status.DISABLED, null);
        store.addIdentity(disabled.id, ISSUER, "sub-disabled");

        OidcAccountService.DeniedException denied = assertThrows(
                OidcAccountService.DeniedException.class,
                () -> service(true, true).resolve(new OidcAccountService.Claims(
                        ISSUER, "sub-disabled", "ada@acme.test", true, "ada", "Ada")));

        assertEquals(OidcAccountService.Denial.ACCOUNT_DISABLED, denied.denial());
        assertEquals("account_disabled", denied.denial().queryValue());
    }

    @Test
    void foreignIssuerIsRejectedBeforeResolution() {
        OidcAccountService.DeniedException denied = assertThrows(
                OidcAccountService.DeniedException.class,
                () -> service(true, true).resolve(new OidcAccountService.Claims(
                        "https://evil.example.test", "sub-1", "ada@acme.test", true, "ada", "Ada")));

        assertEquals(OidcAccountService.Denial.NOT_PROVISIONED, denied.denial());
        assertTrue(store.users.isEmpty());
    }

    @Test
    void oidcSettingsRejectsHalfConfiguredProviderAtStartup() {
        OidcSettings disabled = new OidcSettings(false, "", "", "", "SSO", true, false);
        disabled.validateConfiguration();
        assertFalse(disabled.enabled());

        OidcSettings missingIssuer = new OidcSettings(true, "", "client", "secret", "SSO", true, false);
        assertFalse(missingIssuer.enabled());
        IllegalStateException errIssuer = assertThrows(
                IllegalStateException.class, missingIssuer::validateConfiguration);
        assertTrue(errIssuer.getMessage().contains("TIDECHECK_OIDC_ISSUER_URL"));

        OidcSettings missingClient = new OidcSettings(true, ISSUER, " ", "secret", "SSO", true, false);
        IllegalStateException errClient = assertThrows(
                IllegalStateException.class, missingClient::validateConfiguration);
        assertTrue(errClient.getMessage().contains("TIDECHECK_OIDC_CLIENT_ID"));

        OidcSettings missingSecret = new OidcSettings(true, ISSUER, "client", "", "SSO", true, false);
        IllegalStateException errSecret = assertThrows(
                IllegalStateException.class, missingSecret::validateConfiguration);
        assertTrue(errSecret.getMessage().contains("TIDECHECK_OIDC_CLIENT_SECRET"));
    }

    private static final class InMemoryAccountStore implements OidcAccountService.Store {
        private final AtomicLong seq = new AtomicLong(1);
        private final List<User> users = new ArrayList<>();
        private final List<UserIdentity> identities = new ArrayList<>();

        User addUser(String username, String email, User.Role role, User.Status status, String hash) {
            User user = new User();
            user.id = UUID.randomUUID();
            user.username = username;
            user.email = email;
            user.role = role;
            user.status = status;
            user.passwordHash = hash;
            users.add(user);
            return user;
        }

        void addIdentity(UUID userId, String issuer, String subject) {
            UserIdentity identity = new UserIdentity();
            identity.id = UUID.randomUUID();
            identity.userId = userId;
            identity.issuer = issuer;
            identity.subject = subject;
            identities.add(identity);
        }

        @Override
        public Optional<UserIdentity> findIdentity(String issuer, String subject) {
            return identities.stream()
                    .filter(i -> i.issuer.equals(issuer) && i.subject.equals(subject))
                    .findFirst();
        }

        @Override
        public Optional<User> findUserById(UUID id) {
            return users.stream().filter(u -> u.id.equals(id)).findFirst();
        }

        @Override
        public Optional<User> findUserByEmailIgnoreCase(String normalizedEmail) {
            return users.stream()
                    .filter(u -> u.email != null && u.email.trim().toLowerCase(Locale.ROOT).equals(normalizedEmail))
                    .findFirst();
        }

        @Override
        public long countIdentitiesForUserAndIssuer(UUID userId, String issuer) {
            return identities.stream()
                    .filter(i -> i.userId.equals(userId) && i.issuer.equals(issuer))
                    .count();
        }

        @Override
        public long countUsersByUsernameIgnoreCase(String lowercaseUsername) {
            return users.stream()
                    .filter(u -> u.username.toLowerCase(Locale.ROOT).equals(lowercaseUsername))
                    .count();
        }

        @Override
        public void persistUser(User user) {
            if (user.id == null) {
                user.id = UUID.randomUUID();
            }
            users.add(user);
        }

        @Override
        public void persistIdentity(UserIdentity identity) {
            if (identity.id == null) {
                identity.id = UUID.randomUUID();
            }
            identities.add(identity);
        }
    }
}
