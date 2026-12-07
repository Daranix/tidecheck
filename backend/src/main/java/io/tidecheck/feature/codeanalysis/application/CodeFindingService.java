package io.tidecheck.feature.codeanalysis.application;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.Finding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeFindingService {

    private final EntityManager entityManager;

    public record CodeFindingView(
            String source,
            UUID id,
            UUID codeRepositoryId,
            String codeRepositoryName,
            UUID analysisJobId,
            String ruleId,
            Finding.Severity severity,
            String filePath,
            Integer startLine,
            Integer endLine,
            String message,
            String codeSnippet,
            Finding.Status status,
            Instant createdAt) {
    }

    public PageView<CodeFindingView> search(
            Finding.Severity severity,
            Finding.Status status,
            UUID codeRepositoryId,
            String query,
            Integer page,
            Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        QueryParts parts = queryParts(severity, status, codeRepositoryId, query);

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(f) from CodeAnalysisFinding f where " + parts.where(), Long.class);
        setParameters(countQuery, parts.parameters());
        long totalItems = countQuery.getSingleResult();

        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        TypedQuery<CodeAnalysisFinding> resultQuery = entityManager.createQuery(
                "select f from CodeAnalysisFinding f where " + parts.where()
                        + " order by f.createdAt desc, f.id desc",
                CodeAnalysisFinding.class);
        setParameters(resultQuery, parts.parameters());
        List<CodeAnalysisFinding> findings = resultQuery
                .setFirstResult((effectivePage - 1) * resolvedSize)
                .setMaxResults(resolvedSize)
                .getResultList();

        return PageView.of(
                mapFindings(findings),
                totalItems,
                effectivePage,
                resolvedSize);
    }

    @Transactional
    public boolean setStatus(UUID findingId, Finding.Status status) {
        CodeAnalysisFinding finding = CodeAnalysisFinding.findById(findingId);
        if (finding == null) {
            return false;
        }
        finding.status = status;
        return true;
    }

    private List<CodeFindingView> mapFindings(List<CodeAnalysisFinding> findings) {
        if (findings.isEmpty()) {
            return List.of();
        }
        List<UUID> jobIds = findings.stream().map(finding -> finding.jobId).distinct().toList();
        List<CodeAnalysisJob> jobs = CodeAnalysisJob.list("id in ?1", jobIds);
        Map<UUID, CodeAnalysisJob> jobsById = new HashMap<>();
        for (CodeAnalysisJob job : jobs) {
            jobsById.put(job.id, job);
        }
        List<UUID> repositoryIds = jobs.stream()
                .map(job -> job.codeRepositoryId)
                .distinct()
                .toList();
        Map<UUID, CodeRepository> repositoriesById = new HashMap<>();
        if (!repositoryIds.isEmpty()) {
            for (CodeRepository repository
                    : CodeRepository.<CodeRepository>list("id in ?1", repositoryIds)) {
                repositoriesById.put(repository.id, repository);
            }
        }

        return findings.stream().map(finding -> {
            CodeAnalysisJob job = jobsById.get(finding.jobId);
            CodeRepository repository =
                    job == null ? null : repositoriesById.get(job.codeRepositoryId);
            return new CodeFindingView(
                    "CODE",
                    finding.id,
                    job == null ? null : job.codeRepositoryId,
                    repository == null ? null : repository.name,
                    finding.jobId,
                    finding.ruleId,
                    Finding.Severity.valueOf(finding.severity),
                    finding.filePath,
                    finding.startLine,
                    finding.endLine,
                    finding.message,
                    finding.codeSnippet,
                    finding.status,
                    finding.createdAt);
        }).toList();
    }

    private static QueryParts queryParts(
            Finding.Severity severity,
            Finding.Status status,
            UUID codeRepositoryId,
            String query) {
        List<String> filters = new ArrayList<>();
        Map<String, Object> parameters = new HashMap<>();

        if (severity != null) {
            filters.add("f.severity = :severity");
            parameters.put("severity", severity.name());
        }
        if (status != null) {
            filters.add("f.status = :status");
            parameters.put("status", status);
        }
        if (codeRepositoryId != null) {
            filters.add("f.jobId in (select j.id from CodeAnalysisJob j"
                    + " where j.codeRepositoryId = :codeRepositoryId)");
            parameters.put("codeRepositoryId", codeRepositoryId);
        }
        if (query != null && !query.isBlank()) {
            filters.add("""
                    (
                        lower(f.ruleId) like :query
                        or lower(f.filePath) like :query
                        or lower(f.message) like :query
                        or f.jobId in (
                            select j.id from CodeAnalysisJob j
                            where j.codeRepositoryId in (
                                select r.id from CodeRepository r where lower(r.name) like :query
                            )
                        )
                    )
                    """);
            parameters.put("query", "%" + query.trim().toLowerCase(Locale.ROOT) + "%");
        }

        return new QueryParts(
                filters.isEmpty() ? "1 = 1" : String.join(" and ", filters),
                parameters);
    }

    private static void setParameters(
            TypedQuery<?> query, Map<String, Object> parameters) {
        parameters.forEach(query::setParameter);
    }

    private record QueryParts(String where, Map<String, Object> parameters) {
    }
}
