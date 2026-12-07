package io.tidecheck.domain;

import java.util.UUID;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One refresh-token family ("session"), identified by the stable {@code jtid} shared by every
 * access and refresh token of a device.
 *
 * <p>The current and previous refresh hashes implement rotation with reuse detection: presenting
 * the previous hash again means the token was replayed, and the whole family is revoked.
 */
@Entity
@Table(name = "sessions")
public class UserSession extends PanacheEntityBase {

    @Id
    public String jtid;

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    @Column(name = "current_refresh_hash", nullable = false, unique = true)
    public String currentRefreshHash;

    @Column(name = "previous_refresh_hash")
    public String previousRefreshHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    public Instant lastSeenAt = Instant.now();

    /** Absolute cap: never renewed by rotation. */
    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "revoked_at")
    public Instant revokedAt;

    public boolean isActive(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }
}
