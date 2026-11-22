package io.tidecheck.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User extends IdentityEntity {

    /** Authorization is coarse on purpose: only user management is privileged today. */
    public enum Role {
        ADMIN,
        MEMBER
    }

    public enum Status {
        ACTIVE,
        DISABLED
    }

    @Column(nullable = false, updatable = false)
    public String username;

    /** Null for accounts that only sign in through an identity provider. */
    @Column(nullable = true)
    public String passwordHash;

    @Column(nullable = true)
    public String email;

    @Column(name = "display_name", nullable = true)
    public String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Role role = Role.MEMBER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status = Status.ACTIVE;

    /**
     * Monotonic counter embedded in every session token. Bumping it revokes every session
     * minted before the change (password rotation, role change, disable).
     */
    @Column(nullable = false)
    public int sessionEpoch = 0;

    @Column
    public Instant lastLoginAt;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isBlank();
    }

    /** Rotates the hash and revokes every existing session of this account. */
    public void rotatePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        touchSecurity();
    }

    /** Applies a security-relevant change and revokes every existing session. */
    public void touchSecurity() {
        this.sessionEpoch++;
        this.updatedAt = Instant.now();
    }
}
