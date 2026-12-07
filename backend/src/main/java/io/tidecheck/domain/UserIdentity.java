package io.tidecheck.domain;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Link between a local operator and an identity presented by an OpenID Connect provider.
 * The pair {@code (issuer, subject)} is the only trusted key: usernames and email addresses
 * are never used to decide which account an assertion belongs to.
 */
@Entity
@Table(name = "user_identities")
public class UserIdentity extends IdentityEntity {

    @Column(nullable = false)
    public UUID userId;

    @Column(nullable = false)
    public String issuer;

    @Column(nullable = false)
    public String subject;

    @Column
    public String email;

    @Column
    public String displayName;

    @Column(nullable = false)
    public Instant createdAt = Instant.now();

    @Column
    public Instant lastLoginAt;

    public static Optional<UserIdentity> findByIssuerAndSubject(String issuer, String subject) {
        if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            return Optional.empty();
        }
        return UserIdentity.<UserIdentity>find("issuer = ?1 and subject = ?2", issuer, subject)
                .firstResultOptional();
    }

    public static List<UserIdentity> listForUsers(List<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        return UserIdentity.list("userId in ?1", userIds);
    }

    public static long countForUserAndIssuer(UUID userId, String issuer) {
        return UserIdentity.count("userId = ?1 and issuer = ?2", userId, issuer);
    }
}
