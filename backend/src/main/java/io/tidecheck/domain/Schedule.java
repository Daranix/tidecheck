package io.tidecheck.domain;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "schedules")
public class Schedule extends IdentityEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(name = "image_id")
    public UUID imageId;

    @Column(nullable = false)
    public String cron;

    @Convert(converter = StringArrayConverter.class)
    @Column(nullable = false)
    public String[] scanners;

    @Column(nullable = false)
    public boolean enabled = true;

    public Instant nextRunAt;

    public Instant lastRunAt;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();
}
