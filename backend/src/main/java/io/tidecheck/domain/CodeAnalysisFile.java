package io.tidecheck.domain;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** One source file listed by an analysis run; feeds the repository inventory and file listing. */
@Entity
@Table(name = "code_analysis_files")
public class CodeAnalysisFile extends IdentityEntity {

    @Column(name = "job_id", nullable = false)
    public UUID jobId;

    @Column(name = "file_path", nullable = false)
    public String filePath;

    @Column(nullable = false)
    public String language;

    @Column(name = "line_count", nullable = false)
    public Integer lineCount = 0;
}
