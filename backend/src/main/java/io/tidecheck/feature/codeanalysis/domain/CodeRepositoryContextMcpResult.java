package io.tidecheck.feature.codeanalysis.domain;

import io.quarkus.runtime.annotations.RegisterForReflection;
import lombok.Builder;

/** Typed MCP response payload for {@code get_code_repository_context}. */
@RegisterForReflection
@Builder
public record CodeRepositoryContextMcpResult(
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
        int chunks,
        boolean ragUsed,
        String context) {

    public static CodeRepositoryContextMcpResult fromBundle(RepoContextBundle bundle) {
        return CodeRepositoryContextMcpResult.builder()
                .repositoryName(bundle.repositoryName())
                .branch(bundle.branch())
                .commit(bundle.commit())
                .totalFiles(bundle.totalFiles())
                .includedFiles(bundle.includedFiles())
                .skippedFiles(bundle.skippedFiles())
                .totalLines(bundle.totalLines())
                .totalChars(bundle.totalChars())
                .estimatedTokens(bundle.estimatedTokens())
                .truncated(bundle.truncated())
                .semgrepFindingCount(bundle.semgrepFindingCount())
                .linkedImageReference(bundle.linkedImageReference())
                .linkedImageFindingCount(bundle.linkedImageFindingCount())
                .linkedImagePackageCount(bundle.linkedImagePackageCount())
                .chunks(0)
                .ragUsed(false)
                .context(bundle.promptContent())
                .build();
    }
}
