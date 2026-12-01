package io.tidecheck.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "code_analysis_jobs")
public class CodeAnalysisJob extends IdentityEntity {

    @Column(name = "code_repository_id", nullable = false)
    public Long codeRepositoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Status status = Status.QUEUED;

    @Column(nullable = false)
    public String branch;

    @Column(name = "commit_hash")
    public String commit;

    @Column(name = "error_message")
    public String errorMessage;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    public Instant startedAt;

    public Instant finishedAt;

    public enum Status {
        QUEUED, RUNNING, COMPLETED, FAILED
    }
}
