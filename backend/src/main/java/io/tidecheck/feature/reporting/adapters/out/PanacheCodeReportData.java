package io.tidecheck.feature.reporting.adapters.out;

import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.CodeRule;
import io.tidecheck.feature.reporting.domain.CodeReportFinding;
import io.tidecheck.feature.reporting.domain.CodeReportSource;
import io.tidecheck.feature.reporting.ports.out.CodeReportDataPort;
import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Driven adapter: reads the code analysis job, its repository and its findings through Panache. */
@ApplicationScoped
public class PanacheCodeReportData implements CodeReportDataPort {

    @Override
    public Optional<CodeReportSource> load(UUID codeRepositoryId, UUID codeAnalysisJobId) {
        CodeAnalysisJob job = CodeAnalysisJob.findById(codeAnalysisJobId);
        if (job == null || codeRepositoryId == null || !codeRepositoryId.equals(job.codeRepositoryId)) {
            return Optional.empty();
        }
        CodeRepository repository = CodeRepository.findById(codeRepositoryId);
        List<CodeAnalysisFinding> entities = CodeAnalysisFinding
                .<CodeAnalysisFinding>find("jobId", Sort.by("filePath").and("startLine"), codeAnalysisJobId)
                .list();
        Map<String, String> messages = messages(entities);
        List<CodeReportFinding> findings = entities.stream()
                .map(finding -> toReportFinding(finding, messages))
                .toList();
        return Optional.of(new CodeReportSource(
                codeRepositoryId,
                repository == null ? "" : nullToEmpty(repository.name),
                repository == null ? "" : nullToEmpty(repository.gitUrl),
                job.branch,
                job.commit,
                job.id,
                job.status == null ? "" : job.status.name(),
                job.createdAt,
                job.startedAt,
                job.finishedAt,
                job.fileCount == null ? 0 : job.fileCount,
                job.lineCount == null ? 0L : job.lineCount,
                findings));
    }

    private static Map<String, String> messages(List<CodeAnalysisFinding> findings) {
        List<String> ruleIds = findings.stream()
                .map(finding -> finding.ruleId)
                .distinct()
                .toList();
        if (ruleIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> messages = new HashMap<>();
        for (CodeRule rule : CodeRule.<CodeRule>list("ruleId in ?1", ruleIds)) {
            messages.put(rule.ruleId, rule.message);
        }
        return messages;
    }

    private static CodeReportFinding toReportFinding(
            CodeAnalysisFinding finding, Map<String, String> messages) {
        return new CodeReportFinding(
                finding.ruleId,
                Severity.from(finding.severity),
                finding.filePath,
                finding.startLine == null ? 0 : finding.startLine,
                finding.endLine == null ? 0 : finding.endLine,
                messages.get(finding.ruleId),
                finding.codeSnippet,
                finding.ignored,
                finding.note);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
