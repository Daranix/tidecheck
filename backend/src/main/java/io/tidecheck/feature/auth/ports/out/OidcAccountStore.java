package io.tidecheck.feature.auth.ports.out;

import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import java.util.Optional;
import java.util.UUID;

/** Outbound port for the OIDC account linking and provisioning flow. */
public interface OidcAccountStore {

    Optional<UserIdentity> findIdentity(String issuer, String subject);

    Optional<User> findUserById(UUID id);

    Optional<User> findUserByEmailIgnoreCase(String normalizedEmail);

    long countIdentitiesForUserAndIssuer(UUID userId, String issuer);

    long countUsersByUsernameIgnoreCase(String lowercaseUsername);

    void persistUser(User user);

    void persistIdentity(UserIdentity identity);
}
