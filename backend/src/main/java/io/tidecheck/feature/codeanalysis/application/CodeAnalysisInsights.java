package io.tidecheck.feature.codeanalysis.application;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.domain.CodeAnalysisFile;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only queries behind the code repository insight views (inventory, per-file findings and
 * per-repository vulnerability totals). Kept apart from {@link CodeAnalysisService} so the
 * repository listing can be enriched without depending on the analysis runner.
 */
@ApplicationScoped
public class CodeAnalysisInsights {

    public record FindingsTally(int total, Map<String, Integer> bySeverity) {

        public static FindingsTally empty() {
            return new FindingsTally(0, Map.of());
        }
    }

    public record InventoryRow(
            String path, String language, int lines, Map<String, Integer> findingCounts) {
    }

    public record LanguageRow(String language, int files, long lines) {
    }

    public record Inventory(
            int fileCount,
            long lineCount,
            boolean truncated,
            List<LanguageRow> languages,
            List<InventoryRow> files) {

        public static Inventory empty() {
            return new Inventory(0, 0, false, List.of(), List.of());
        }
    }

    /** An analysis run with its finding tally; {@code inventory} is only loaded for the summary. */
    public record Snapshot(CodeAnalysisJob job, FindingsTally tally, Inventory inventory) {
    }

    /** Newest analysis for a repository, whatever its status. */
    public CodeAnalysisJob latest(UUID codeRepositoryId) {
        return QuarkusTransaction.requiringNew().call(() -> CodeAnalysisJob
                .find("codeRepositoryId = ?1 order by createdAt desc, id desc", codeRepositoryId)
                .firstResult());
    }

    /** Newest completed analysis of the repository with its full inventory, or {@code null}. */
    public Snapshot completedSummary(UUID codeRepositoryId) {        return QuarkusTransaction.requiringNew().call(() -> {
            CodeAnalysisJob job = latestCompleted(codeRepositoryId);
            return job == null ? null : snapshot(job, true);
        });
    }

    /** Newest completed analysis per repository, without the file listing. */
    public Map<UUID, Snapshot> completedSummaries(Collection<UUID> repositoryIds) {
        if (repositoryIds == null || repositoryIds.isEmpty()) {
            return Map.of();
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            List<CodeAnalysisJob> jobs = CodeAnalysisJob.find(
                            "id in (select max(latest.id) from CodeAnalysisJob latest"
                                    + " where latest.codeRepositoryId in ?1 and latest.status = ?2"
                                    + " group by latest.codeRepositoryId)",
                            List.copyOf(repositoryIds),
                            CodeAnalysisJob.Status.COMPLETED)
                    .list();
            Map<UUID, Snapshot> snapshots = new LinkedHashMap<>();
            for (CodeAnalysisJob job : jobs) {
                snapshots.put(job.codeRepositoryId, snapshot(job, false));
            }
            return snapshots;
        });
    }

    /** Severity tally of one analysis run. */
    public FindingsTally tally(UUID jobId) {
        return QuarkusTransaction.requiringNew().call(() -> tally(findingsByFile(jobId)));
    }

    private static CodeAnalysisJob latestCompleted(UUID codeRepositoryId) {
        return CodeAnalysisJob.find(
                        "codeRepositoryId = ?1 and status = ?2 order by createdAt desc, id desc",
                        codeRepositoryId,
                        CodeAnalysisJob.Status.COMPLETED)
                .firstResult();
    }

    private static Snapshot snapshot(CodeAnalysisJob job, boolean withInventory) {
        Map<String, Map<String, Integer>> findingsByFile = findingsByFile(job.id);
        FindingsTally tally = tally(findingsByFile);
        if (!withInventory) {
            return new Snapshot(job, tally, null);
        }
        List<CodeAnalysisFile> files =
                CodeAnalysisFile.list("jobId = ?1 order by filePath", job.id);
        List<InventoryRow> rows = new ArrayList<>(files.size());
        for (CodeAnalysisFile file : files) {
            rows.add(new InventoryRow(
                    file.filePath,
                    file.language,
                    file.lineCount == null ? 0 : file.lineCount,
                    findingsByFile.getOrDefault(file.filePath, Map.of())));
        }
        int fileCount = job.fileCount == null ? rows.size() : job.fileCount;
        long lineCount = job.lineCount == null
                ? rows.stream().mapToLong(InventoryRow::lines).sum()
                : job.lineCount;
        boolean truncated = rows.size() >= CodeInventory.MAX_FILES;
        return new Snapshot(job, tally, new Inventory(fileCount, lineCount, truncated,
                languages(job.id), List.copyOf(rows)));
    }

    private static FindingsTally tally(Map<String, Map<String, Integer>> findingsByFile) {
        Map<String, Integer> bySeverity = new HashMap<>();
        int total = 0;
        for (Map<String, Integer> counts : findingsByFile.values()) {
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                bySeverity.merge(entry.getKey(), entry.getValue(), Integer::sum);
                total += entry.getValue();
            }
        }
        return new FindingsTally(total, Map.copyOf(bySeverity));
    }

    private static Map<String, Map<String, Integer>> findingsByFile(UUID jobId) {
        List<Object[]> rows = CodeAnalysisFinding.getEntityManager()
                .createQuery(
                        "select finding.filePath, finding.severity, count(finding)"
                                + " from CodeAnalysisFinding finding where finding.jobId = :jobId"
                                + " group by finding.filePath, finding.severity",
                        Object[].class)
                .setParameter("jobId", jobId)
                .getResultList();
        Map<String, Map<String, Integer>> byFile = new HashMap<>();
        for (Object[] row : rows) {
            String path = (String) row[0];
            String severity = (String) row[1];
            int count = ((Number) row[2]).intValue();
            byFile.computeIfAbsent(path, ignored -> new LinkedHashMap<>()).merge(
                    severity, count, Integer::sum);
        }
        return byFile;
    }

    private static List<LanguageRow> languages(UUID jobId) {
        List<Object[]> rows = CodeAnalysisFile.getEntityManager()
                .createQuery(
                        "select file.language, count(file), coalesce(sum(file.lineCount), 0)"
                                + " from CodeAnalysisFile file where file.jobId = :jobId"
                                + " group by file.language order by count(file) desc, file.language",
                        Object[].class)
                .setParameter("jobId", jobId)
                .getResultList();
        List<LanguageRow> languages = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            languages.add(new LanguageRow(
                    (String) row[0],
                    ((Number) row[1]).intValue(),
                    ((Number) row[2]).longValue()));
        }
        return List.copyOf(languages);
    }
}
