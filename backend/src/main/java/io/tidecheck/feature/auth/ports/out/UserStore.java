package io.tidecheck.feature.auth.ports.out;

import io.tidecheck.domain.User;
import io.tidecheck.domain.UserIdentity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Outbound port for operator account persistence. */
public interface UserStore {

    Optional<User> findByUsername(String username);

    Optional<User> findById(UUID id);

    long countByUsername(String username);

    long countByUsernameIgnoreCase(String lowercaseUsername);

    long countByEmailIgnoreCase(String lowercaseEmail, UUID exceptId);

    long countActiveAdministrators();

    UserPage listUsers(String filterLowercase, int pageIndexZeroBased, int size);

    List<UserIdentity> listIdentitiesForUsers(List<UUID> userIds);

    void persistUser(User user);

    void deleteUserAndIdentities(User user);
}
