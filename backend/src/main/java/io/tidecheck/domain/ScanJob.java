package io.tidecheck.domain;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "scan_jobs")
public class ScanJob extends IdentityEntity {

    @Column(name = "image_id", nullable = false)
    public UUID imageId;

    @Column(name = "schedule_id")
    public UUID scheduleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status = Status.QUEUED;

    @Convert(converter = StringArrayConverter.class)
    @Column(nullable = false)
    public String[] scanners;

    @Column(nullable = false)
    public String triggeredBy = "user";

    public byte[] rawReport;

    /** True when the job completed but at least one scanner failed. */
    @Column(nullable = false)
    public boolean partial = false;

    public String errorMessage;

    /** Quartz instance id of the node that claimed the job, used by multi-node recovery. */
    public String workerId;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    public Instant startedAt;

    public Instant finishedAt;

    public enum Status {
        QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED;

        /** QUEUED or RUNNING: the job still owns the image's single active scan slot. */
        public boolean isActive() {
            return this == QUEUED || this == RUNNING;
        }

        /** Terminal: COMPLETED, FAILED or CANCELLED. */
        public boolean isFinished() {
            return !isActive();
        }
    }
}
