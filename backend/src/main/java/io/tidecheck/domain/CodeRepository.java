package io.tidecheck.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "code_repositories")
public class CodeRepository extends IdentityEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(name = "git_url", nullable = false)
    public String gitUrl;

    @Column(nullable = false)
    public String branch = "main";

    @Column(name = "credentials_encrypted")
    public byte[] credentialsEncrypted;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();
}
