package io.tidecheck.domain;

import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Source of one flagged file, kept per analysis run so the UI can show the whole file with its
 * findings marked after the Git checkout has been removed.
 */
@Entity
@Table(name = "code_analysis_file_contents")
public class CodeAnalysisFileContent extends IdentityEntity {

    @Column(name = "job_id", nullable = false)
    public UUID jobId;

    @Column(name = "file_path", nullable = false)
    public String filePath;

    @Column(nullable = false, columnDefinition = "text")
    public String content;

    @Column(nullable = false)
    public boolean truncated = false;
}
