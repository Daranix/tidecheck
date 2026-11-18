package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "repositories")
public class Repository extends PanacheEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(nullable = false)
    public String url;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public RepositoryType repositoryType = RepositoryType.REGISTRY;

    public byte[] credentialsEncrypted;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public enum RepositoryType {
        REGISTRY, OCI
    }
}
