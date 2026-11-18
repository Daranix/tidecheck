package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "scan_jobs")
public class ScanJob extends PanacheEntity {

    @Column(name = "image_id", nullable = false)
    public Long imageId;

    @Column(name = "schedule_id")
    public Long scheduleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status = Status.QUEUED;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    public String[] scanners;

    @Column(nullable = false)
    public String triggeredBy = "user";

    public byte[] rawReport;

    public String errorMessage;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    public Instant startedAt;

    public Instant finishedAt;

    public enum Status {
        QUEUED, RUNNING, COMPLETED, FAILED
    }
}
