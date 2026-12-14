package io.tidecheck.feature.codeanalysis.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.quarkus.runtime.annotations.RegisterForReflection;
import lombok.Builder;

/** Metadata emitted at the start of a whole-repository AI deep audit stream. */
@RegisterForReflection
@Builder
public record RepoContextMeta(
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
        String modelId,
        String focus,
        int chunks,
        boolean ragUsed) implements RepoAuditStreamEvent {

    @Override
    @JsonIgnore
    public String eventName() {
        return "context";
    }

    public static RepoContextMeta fromBundle(
            RepoContextBundle bundle, String modelId, RepoAuditFocus focus) {
        return RepoContextMeta.builder()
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
                .modelId(modelId)
                .focus(focus.name())
                .chunks(0)
                .ragUsed(false)
                .build();
    }
}
