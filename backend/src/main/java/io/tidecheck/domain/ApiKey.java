package io.tidecheck.domain;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/** Admin-owned API key used by external MCP and REST integrations. */
@Entity
@Table(name = "api_keys")
public class ApiKey extends IdentityEntity {

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    @Column(nullable = false)
    public String name;

    @Column(name = "key_prefix", nullable = false)
    public String keyPrefix;

    @Column(name = "key_hash", nullable = false, unique = true)
    public String keyHash;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "last_used_at")
    public Instant lastUsedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(name = "revoked_at")
    public Instant revokedAt;

    /** PAT-like capabilities granted to this key; the owner chooses them at creation. */
    @Convert(converter = StringArrayConverter.class)
    @Column(nullable = false)
    public String[] scopes = new String[0];
}
