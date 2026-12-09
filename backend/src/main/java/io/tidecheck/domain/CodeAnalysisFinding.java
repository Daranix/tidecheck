package io.tidecheck.domain;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "code_analysis_findings")
public class CodeAnalysisFinding extends IdentityEntity {

    @Column(name = "job_id", nullable = false)
    public UUID jobId;

    @Column(name = "rule_id", nullable = false)
    public String ruleId;

    @Column(nullable = false)
    public String severity;

    @Column(name = "file_path", nullable = false)
    public String filePath;

    @Column(name = "start_line", nullable = false)
    public Integer startLine;

    @Column(name = "end_line", nullable = false)
    public Integer endLine;

    @Column(nullable = false, length = 500)
    public String message;

    @Column(name = "code_snippet", length = 500)
    public String codeSnippet;

    /** Accepted risk marker: informational only, it never removes the finding from a report. */
    @Column(nullable = false)
    public boolean ignored = false;

    /** Optional free-text note, used as the justification when a finding is ignored. */
    public String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();
}
