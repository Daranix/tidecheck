package io.tidecheck.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "repositories")
public class Repository extends IdentityEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(nullable = false)
    public String url;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public RepositoryType repositoryType = RepositoryType.GENERIC;

    public byte[] credentialsEncrypted;

    @Column(name = "code_source_url")
    public String codeSourceUrl;

    @Column(name = "code_source_branch", nullable = false)
    public String codeSourceBranch = "main";

    @Column(name = "code_source_credentials_encrypted")
    public byte[] codeSourceCredentialsEncrypted;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public enum RepositoryType {
        DOCKER_HUB, GHCR, GITLAB, GITEA, GENERIC, NEXUS3, AZURE, GAR
    }
}
