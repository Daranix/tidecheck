package io.tidecheck.domain;

import java.util.UUID;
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
    public UUID codeRepositoryId;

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

    /** Source files listed by this run; zero while queued or when the inventory was empty. */
    @Column(name = "file_count", nullable = false)
    public Integer fileCount = 0;

    /** Total lines across the listed files. */
    @Column(name = "line_count", nullable = false)
    public Long lineCount = 0L;

    public enum Status {
        QUEUED, RUNNING, COMPLETED, FAILED
    }
}
