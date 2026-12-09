package io.tidecheck.feature.reporting.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything the code report needs from the persisted state of one code analysis job. */
public record CodeReportSource(
        UUID codeRepositoryId,
        String repositoryName,
        String gitUrl,
        String branch,
        String commit,
        UUID jobId,
        String jobStatus,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        int fileCount,
        long lineCount,
        List<CodeReportFinding> findings) {

    public CodeReportSource {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public String shortCommit() {
        return commit == null || commit.isBlank() ? "" : commit.substring(0, Math.min(12, commit.length()));
    }
}
