package io.tidecheck.feature.codeanalysis.domain;

import lombok.Builder;

/** Packed whole-repository source, Semgrep findings, and optional container SBOM/CVE context. */
@Builder
public record RepoContextBundle(
        String repositoryName,
        String branch,
        String commit,
        int totalFiles,
        int includedFiles,
        int skippedFiles,
        long totalLines,
        int totalChars,
        int estimatedTokens,
        boolean truncated,
        int semgrepFindingCount,
        String linkedImageReference,
        int linkedImageFindingCount,
        int linkedImagePackageCount,
        String promptContent) {
}
