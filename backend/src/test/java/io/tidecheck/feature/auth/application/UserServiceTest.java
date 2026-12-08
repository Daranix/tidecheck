package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.ports.out.UserPage;
import io.tidecheck.feature.auth.ports.out.UserStore;
import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.auth.domain.UpdateUser;
import io.tidecheck.feature.auth.domain.RegisterUser;
import io.tidecheck.feature.auth.domain.UserView;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.api.PageView;
import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserServiceTest {

    private InMemoryUserStore UserStore;
    private UserService service;

    @BeforeEach
    void setUp() {
        UserStore = new InMemoryUserStore();
        service = new UserService(UserStore);
    }

    @Test
    void bootstrapSeedsAdminOnceAndLeavesExistingRoleUntouched() {
        assertTrue(service.ensureBootstrapUser("admin", "bootstrap-pass-123"));
        assertFalse(service.ensureBootstrapUser("admin", "different-pass-123"));
        assertEquals(User.Role.ADMIN, service.roleOf("admin").orElseThrow());

        User member = service.createUser("existing-member", "member-pass-123");
        assertEquals(User.Role.MEMBER, member.role);
        assertFalse(service.ensureBootstrapUser("existing-member", "override-pass-123"));
        assertEquals(User.Role.MEMBER, service.roleOf("existing-member").orElseThrow());
    }

    @Test
    void createListFilterAndDeleteManageUsersSafely() {
        service.ensureBootstrapUser("admin", "admin-pass-12345");
        UserView ada = service.create(new RegisterUser(
                "ada", "ada@acme.test", null, "ada-secret-password".toCharArray()));
        UserView bob = service.create(new RegisterUser(
                "bob", "bob@example.org", User.Role.ADMIN, "bob-secret-password".toCharArray()));

        assertEquals(User.Role.MEMBER, ada.role());
        assertEquals(User.Status.ACTIVE, ada.status());
        assertTrue(ada.hasPassword());
        assertEquals(List.of("LOCAL"), ada.authSources());

        PageView<UserView> all = service.list(null, 1, 100);
        assertEquals(List.of("ada", "admin", "bob"),
                all.items().stream().map(UserView::username).toList());

        PageView<UserView> filtered = service.list("ACME", 1, 100);
        assertEquals(1, filtered.totalItems());
        assertEquals("ada", filtered.items().getFirst().username());

        UserIdentity linked = new UserIdentity();
        linked.id = UUID.randomUUID();
        linked.userId = ada.id();
        linked.issuer = "https://idp.test";
        linked.subject = "sub-ada";
        UserStore.identities.add(linked);

        service.delete(ada.id(), "admin");
        assertTrue(service.findById(ada.id()).isEmpty());
        assertTrue(UserStore.identities.isEmpty());
        assertTrue(service.findById(bob.id()).isPresent());
    }

    @Test
    void rejectsDuplicateUsernameOrEmailAndImmutableUsername() {
        service.ensureBootstrapUser("admin", "admin-pass-12345");
        UserView ada = service.create(new RegisterUser(
                "ada", "ada@acme.test", User.Role.MEMBER, "ada-secret-password".toCharArray()));

        Rejected dupUser = assertThrows(Rejected.class, () ->
                service.create(new RegisterUser(
                        "ADA", "other@acme.test", User.Role.MEMBER, "other-secret-pass".toCharArray())));
        assertEquals(Rejected.Kind.CONFLICT, dupUser.kind());
        assertEquals("username already exists", dupUser.getMessage());

        Rejected dupEmail = assertThrows(Rejected.class, () ->
                service.create(new RegisterUser(
                        "bob", "ADA@ACME.TEST", User.Role.MEMBER, "other-secret-pass".toCharArray())));
        assertEquals(Rejected.Kind.CONFLICT, dupEmail.kind());
        assertEquals("email already in use", dupEmail.getMessage());

        Rejected immutable = assertThrows(Rejected.class, () ->
                service.update(ada.id(), new UpdateUser("ada-renamed", null, null, null), "admin"));
        assertEquals(Rejected.Kind.POLICY, immutable.kind());
        assertEquals("username is immutable", immutable.getMessage());
    }

    @Test
    void enforcesLastAdminAndSelfModificationGuards() {
        service.ensureBootstrapUser("admin", "admin-pass-12345");
        User admin = service.findByUsername("admin").orElseThrow();

        Rejected selfDemote = assertThrows(Rejected.class, () ->
                service.update(admin.id, new UpdateUser(null, null, User.Role.MEMBER, null), "admin"));
        assertEquals("cannot modify your own account", selfDemote.getMessage());

        Rejected selfDelete = assertThrows(Rejected.class, () ->
                service.delete(admin.id, "admin"));
        assertEquals("cannot delete your own account", selfDelete.getMessage());

        Rejected selfReset = assertThrows(Rejected.class, () ->
                service.resetPassword(admin.id, "new-valid-password-1".toCharArray(), "admin"));
        assertEquals("cannot reset your own password here", selfReset.getMessage());

        UserView secondAdmin = service.create(new RegisterUser(
                "admin2", "a2@acme.test", User.Role.ADMIN, "admin2-secret-pass".toCharArray()));
        // Demote admin2 back -> allowed since 'admin' remains active
        UserView demoted = service.update(
                secondAdmin.id(),
                new UpdateUser(null, null, User.Role.MEMBER, null),
                "admin");
        assertEquals(User.Role.MEMBER, demoted.role());

        // Now only 'admin' is active admin; another actor cannot demote/disable/delete 'admin'
        Rejected lastAdminUpdate = assertThrows(Rejected.class, () ->
                service.update(admin.id, new UpdateUser(null, null, null, User.Status.DISABLED), "other"));
        assertEquals("last administrator", lastAdminUpdate.getMessage());

        Rejected lastAdminDelete = assertThrows(Rejected.class, () ->
                service.delete(admin.id, "other"));
        assertEquals("last administrator", lastAdminDelete.getMessage());
    }

    @Test
    void bumpsSessionEpochOnSecurityChangesAndValidatesForSession() {
        service.ensureBootstrapUser("admin", "admin-pass-12345");
        UserView memberView = service.create(new RegisterUser(
                "ada", "ada@acme.test", User.Role.MEMBER, "initial-secret-pass".toCharArray()));
        User member = service.findById(memberView.id()).orElseThrow();
        assertEquals(0, member.sessionEpoch);
        assertTrue(service.forSession("ada", 0).isPresent());

        // Email-only update preserves epoch
        service.update(member.id, new UpdateUser(null, "ada2@acme.test", null, null), "admin");
        assertEquals(0, member.sessionEpoch);

        // Role change bumps epoch
        service.update(member.id, new UpdateUser(null, null, User.Role.ADMIN, null), "admin");
        assertEquals(1, member.sessionEpoch);
        assertTrue(service.forSession("ada", 0).isEmpty());
        assertTrue(service.forSession("ada", 1).isPresent());

        // Admin reset bumps epoch
        service.resetPassword(member.id, "reset-secret-password".toCharArray(), "admin");
        assertEquals(2, member.sessionEpoch);
        assertTrue(service.forSession("ada", 1).isEmpty());
        assertTrue(service.authenticate("ada", "reset-secret-password".toCharArray()).isPresent());

        // Self password change bumps epoch
        User rotated = service.changeOwnPassword(
                "ada",
                "reset-secret-password".toCharArray(),
                "self-changed-password".toCharArray());
        assertEquals(3, rotated.sessionEpoch);
        assertTrue(service.forSession("ada", 2).isEmpty());
        assertTrue(service.forSession("ada", 3).isPresent());

        // Disabling rejects both forSession and authenticate
        service.update(member.id, new UpdateUser(null, null, null, User.Status.DISABLED), "admin");
        assertEquals(4, member.sessionEpoch);
        assertTrue(service.forSession("ada", 4).isEmpty());
        assertTrue(service.authenticate("ada", "self-changed-password".toCharArray()).isEmpty());
    }

    @Test
    void changeOwnPasswordRejectsSsoOnlyAccountsAndWrongCurrentPassword() {
        User ssoOnly = new User();
        ssoOnly.username = "sso-user";
        ssoOnly.role = User.Role.MEMBER;
        ssoOnly.status = User.Status.ACTIVE;
        ssoOnly.passwordHash = null;
        UserStore.persistUser(ssoOnly);

        Rejected noPass = assertThrows(Rejected.class, () ->
                service.changeOwnPassword("sso-user", "anything".toCharArray(), "new-valid-password".toCharArray()));
        assertEquals(Rejected.Kind.CONFLICT, noPass.kind());
        assertEquals("account has no local password", noPass.getMessage());

        service.create(new RegisterUser(
                "local", null, User.Role.MEMBER, "local-valid-password".toCharArray()));
        Rejected badCurrent = assertThrows(Rejected.class, () ->
                service.changeOwnPassword("local", "wrong-pass".toCharArray(), "new-valid-password".toCharArray()));
        assertEquals(Rejected.Kind.INVALID, badCurrent.kind());
        assertEquals("invalid credentials", badCurrent.getMessage());
    }

    @Test
    void updateOwnProfileUpdatesNameAndEmailPreservingEpochAndValidatingUniqueness() {
        UserView ada = service.create(new RegisterUser(
                "ada", "ada@acme.test", User.Role.MEMBER, "ada-secret-password".toCharArray()));
        service.create(new RegisterUser(
                "bob", "bob@acme.test", User.Role.MEMBER, "bob-secret-password".toCharArray()));

        User updated = service.updateOwnProfile("ada", "  Ada Lovelace  ", "  ada.lovelace@acme.test  ");
        assertEquals("Ada Lovelace", updated.displayName);
        assertEquals("ada.lovelace@acme.test", updated.email);
        assertEquals(0, updated.sessionEpoch);

        Rejected duplicateEmail = assertThrows(Rejected.class, () ->
                service.updateOwnProfile("ada", "Ada Lovelace", "BOB@ACME.TEST"));
        assertEquals(Rejected.Kind.CONFLICT, duplicateEmail.kind());
        assertEquals("email already in use", duplicateEmail.getMessage());

        Rejected invalidEmail = assertThrows(Rejected.class, () ->
                service.updateOwnProfile("ada", "Ada", "not-an-email"));
        assertEquals(Rejected.Kind.POLICY, invalidEmail.kind());
        assertEquals("email is not valid", invalidEmail.getMessage());

        Rejected tooLongName = assertThrows(Rejected.class, () ->
                service.updateOwnProfile("ada", "a".repeat(129), "ada@acme.test"));
        assertEquals(Rejected.Kind.POLICY, tooLongName.kind());
        assertEquals("display name is too long", tooLongName.getMessage());

        User cleared = service.updateOwnProfile("ada", "   ", "");
        assertEquals(null, cleared.displayName);
        assertEquals(null, cleared.email);
        assertEquals(ada.id(), cleared.id);
    }

    private static final class InMemoryUserStore implements UserStore {
        private final AtomicLong seq = new AtomicLong(1);
        private final List<User> users = new ArrayList<>();
        private final List<UserIdentity> identities = new ArrayList<>();

        @Override
        public Optional<User> findByUsername(String username) {
            return users.stream().filter(u -> u.username.equals(username)).findFirst();
        }

        @Override
        public Optional<User> findById(UUID id) {
            return users.stream().filter(u -> u.id.equals(id)).findFirst();
        }

        @Override
        public long countByUsername(String username) {
            return users.stream().filter(u -> u.username.equals(username)).count();
        }

        @Override
        public long countByUsernameIgnoreCase(String lowercaseUsername) {
            return users.stream()
                    .filter(u -> u.username.toLowerCase(Locale.ROOT).equals(lowercaseUsername))
                    .count();
        }

        @Override
        public long countByEmailIgnoreCase(String lowercaseEmail, UUID exceptId) {
            return users.stream()
                    .filter(u -> u.email != null && u.email.trim().toLowerCase(Locale.ROOT).equals(lowercaseEmail))
                    .filter(u -> exceptId == null || !u.id.equals(exceptId))
                    .count();
        }

        @Override
        public long countActiveAdministrators() {
            return users.stream()
                    .filter(u -> u.role == User.Role.ADMIN && u.status == User.Status.ACTIVE)
                    .count();
        }

        @Override
        public UserPage listUsers(String filterLowercase, int pageIndexZeroBased, int size) {
            List<User> matched = users.stream()
                    .filter(u -> filterLowercase.isEmpty()
                            || u.username.toLowerCase(Locale.ROOT).contains(filterLowercase)
                            || (u.displayName != null && u.displayName.toLowerCase(Locale.ROOT).contains(filterLowercase))
                            || (u.email != null && u.email.toLowerCase(Locale.ROOT).contains(filterLowercase)))
                    .sorted(Comparator.comparing(u -> u.username))
                    .toList();
            int from = Math.min(matched.size(), pageIndexZeroBased * size);
            int to = Math.min(matched.size(), from + size);
            return new UserPage(matched.subList(from, to), matched.size());
        }

        @Override
        public List<UserIdentity> listIdentitiesForUsers(List<UUID> userIds) {
            return identities.stream().filter(i -> userIds.contains(i.userId)).toList();
        }

        @Override
        public void persistUser(User user) {
            if (user.id == null) {
                user.id = UUID.randomUUID();
            }
            users.add(user);
        }

        @Override
        public void deleteUserAndIdentities(User user) {
            identities.removeIf(i -> i.userId.equals(user.id));
            users.removeIf(u -> u.id.equals(user.id));
        }
    }
}
