package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "schedules")
public class Schedule extends PanacheEntity {

    @Column(nullable = false, updatable = false)
    public String name;

    @Column(name = "image_id", nullable = false)
    public Long imageId;

    @Column(nullable = false)
    public String cron;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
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
