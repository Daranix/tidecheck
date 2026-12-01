package io.tidecheck.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "container_registries")
public class ContainerRegistry extends IdentityEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(nullable = false)
    public String url;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public RegistryType registryType = RegistryType.GENERIC;

    public byte[] credentialsEncrypted;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public enum RegistryType {
        DOCKER_HUB, GHCR, GITLAB, GITEA, GENERIC, NEXUS3, AZURE, GAR
    }
}
