package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "images")
public class Image extends PanacheEntity {

    @Column(nullable = false, updatable = false)
    public String reference;

    public String digest;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public SourceType sourceType = SourceType.REGISTRY;

    @Column(nullable = false)
    public String architecture = "amd64";

    public Long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status = Status.ACTIVE;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public enum SourceType {
        REGISTRY, ARCHIVE
    }

    public enum Status {
        ACTIVE, DELETED
    }
}
