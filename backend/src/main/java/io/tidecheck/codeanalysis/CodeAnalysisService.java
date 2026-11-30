package io.tidecheck.codeanalysis;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Page;
import io.tidecheck.api.PageView;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Repository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeAnalysisService {

    private static final ExecutorService WORKERS = Executors.newVirtualThreadPerTaskExecutor();
    private static final int MAX_DIAGNOSTIC_LENGTH = 500;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final CredentialCipher cipher;
    private final GitSourceCheckout checkout;
    private final SemgrepAdapter semgrep;

    public record CodeAnalysisJobView(
            Long id,
            CodeAnalysisJob.Status status,
            String branch,
            String commit,
            Instant startedAt,
            Instant finishedAt,
            String errorMessage,
            Map<String, Integer> findingCounts) {
    }

    public record CodeAnalysisFindingView(
            Long id,
            String ruleId,
            String severity,
            String filePath,
            Integer startLine,
            Integer endLine,
            String message,
            String codeSnippet) {
    }

    public record CodeAnalysisDetailView(
            CodeAnalysisJobView job,
            List<CodeAnalysisFindingView> findings) {
    }

    public CodeAnalysisJobView start(Long repositoryId) {
        Queued queued = QuarkusTransaction.requiringNew()
                .call(() -> createQueued(repositoryId));
        WORKERS.execute(() -> execute(queued));
        return queued.job();
    }

    public PageView<CodeAnalysisJobView> list(
            Long repositoryId, Integer page, Integer size) {
        return QuarkusTransaction.requiringNew().call(() -> {
            int resolvedPage = PageView.normalizePage(page);
            int resolvedSize = PageView.normalizeSize(size);
            String order = "repositoryId = ?1 order by createdAt desc, id desc";
            var query = CodeAnalysisJob.find(order, repositoryId)
                    .page(Page.of(resolvedPage - 1, resolvedSize));
            long totalItems = CodeAnalysisJob.count("repositoryId", repositoryId);
            int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
            int effectivePage = Math.min(resolvedPage, totalPages);
            List<CodeAnalysisJob> jobs = effectivePage == resolvedPage
                    ? query.list()
                    : CodeAnalysisJob.find(order, repositoryId)
                            .page(Page.of(effectivePage - 1, resolvedSize))
                            .list();
            return PageView.of(jobViews(jobs), totalItems, effectivePage, resolvedSize);
        });
    }

    public CodeAnalysisDetailView find(Long repositoryId, Long jobId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            CodeAnalysisJob job = CodeAnalysisJob.find(
                    "id = ?1 and repositoryId = ?2", jobId, repositoryId).firstResult();
            if (job == null) {
                return null;
            }
            List<CodeAnalysisFinding> findings =
                    CodeAnalysisFinding.find("jobId = ?1 order by id", jobId).list();
            return new CodeAnalysisDetailView(
                    jobView(job, findingCounts(findings)),
                    findings.stream().map(CodeAnalysisService::findingView).toList());
        });
    }

    private Queued createQueued(Long repositoryId) {
        Repository repository = Repository.findById(repositoryId);
        if (repository == null) {
            throw new IllegalArgumentException("Repository not found");
        }
        String url = repository.codeSourceUrl;
        String branch = repository.codeSourceBranch == null || repository.codeSourceBranch.isBlank()
                ? "main"
                : repository.codeSourceBranch.trim();
        validateGitUrl(url);
        validateBranch(branch);

        String credential = repository.codeSourceCredentialsEncrypted == null
                ? null
                : new String(cipher.decrypt(repository.codeSourceCredentialsEncrypted), StandardCharsets.UTF_8);
        CodeAnalysisJob job = new CodeAnalysisJob();
        job.repositoryId = repositoryId;
        job.branch = branch;
        job.status = CodeAnalysisJob.Status.QUEUED;
        job.createdAt = Instant.now();
        job.persistAndFlush();
        return new Queued(
                job.id,
                new CodeAnalysisJobView(
                        job.id, job.status, job.branch, null, null, null, null, Map.of()),
                url,
                branch,
                credential);
    }

    private void execute(Queued queued) {
        updateJob(queued.jobId(), job -> {
            job.status = CodeAnalysisJob.Status.RUNNING;
            job.startedAt = Instant.now();
        });

        String stage = "git";
        try (GitSourceCheckout.Checkout source =
                checkout.checkout(queued.url(), queued.branch(), queued.credential())) {
            stage = "semgrep";
            List<SemgrepAdapter.Finding> results = semgrep.run(source.directory());
            String commit = source.commit();
            updateJob(queued.jobId(), job -> {
                job.commit = commit;
                for (SemgrepAdapter.Finding result : results) {
                    CodeAnalysisFinding finding = new CodeAnalysisFinding();
                    finding.jobId = job.id;
                    finding.ruleId = result.ruleId();
                    finding.severity = result.severity();
                    finding.filePath = result.filePath();
                    finding.startLine = result.startLine();
                    finding.endLine = result.endLine();
                    finding.message = result.message();
                    finding.codeSnippet = result.codeSnippet();
                    finding.status = Finding.Status.OPEN;
                    finding.createdAt = Instant.now();
                    finding.persist();
                }
                job.status = CodeAnalysisJob.Status.COMPLETED;
                job.finishedAt = Instant.now();
            });
        } catch (RuntimeException exception) {
            String failureStage = Thread.currentThread().isInterrupted() ? "interrupted" : stage;
            String error = diagnostic(failureStage, exception);
            updateJob(queued.jobId(), job -> {
                job.status = CodeAnalysisJob.Status.FAILED;
                job.errorMessage = error;
                job.finishedAt = Instant.now();
            });
        }
    }

    private static void updateJob(Long jobId, java.util.function.Consumer<CodeAnalysisJob> update) {
        QuarkusTransaction.requiringNew().run(() -> {
            CodeAnalysisJob job = CodeAnalysisJob.findById(jobId);
            if (job != null) {
                update.accept(job);
            }
        });
    }

    private static List<CodeAnalysisJobView> jobViews(List<CodeAnalysisJob> jobs) {
        if (jobs.isEmpty()) {
            return List.of();
        }
        List<Long> ids = jobs.stream().map(job -> job.id).toList();
        List<CodeAnalysisFinding> findings = CodeAnalysisFinding.list("jobId in ?1", ids);
        Map<Long, List<CodeAnalysisFinding>> byJob = new HashMap<>();
        for (CodeAnalysisFinding finding : findings) {
            byJob.computeIfAbsent(finding.jobId, ignored -> new ArrayList<>()).add(finding);
        }
        return jobs.stream()
                .map(job -> jobView(job, findingCounts(byJob.getOrDefault(job.id, List.of()))))
                .toList();
    }

    private static Map<String, Integer> findingCounts(List<CodeAnalysisFinding> findings) {
        Map<String, Integer> counts = new HashMap<>();
        for (CodeAnalysisFinding finding : findings) {
            counts.merge(finding.severity, 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    private static CodeAnalysisJobView jobView(
            CodeAnalysisJob job, Map<String, Integer> findingCounts) {
        return new CodeAnalysisJobView(
                job.id,
                job.status,
                job.branch,
                job.commit,
                job.startedAt,
                job.finishedAt,
                job.errorMessage,
                findingCounts);
    }

    private static CodeAnalysisFindingView findingView(CodeAnalysisFinding finding) {
        return new CodeAnalysisFindingView(
                finding.id,
                finding.ruleId,
                finding.severity,
                finding.filePath,
                finding.startLine,
                finding.endLine,
                finding.message,
                finding.codeSnippet);
    }

    private static void validateGitUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Code source Git URL is required");
        }
        String url = rawUrl.trim();
        if (url.matches("^[^\\s@]+@[^\\s:]+:.+$")) {
            return;
        }
        try {
            URI parsed = URI.create(url);
            String scheme = parsed.getScheme();
            if (("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && parsed.getHost() != null
                    && !parsed.getHost().isBlank()
                    && parsed.getUserInfo() == null) {
                return;
            }
            if ("ssh".equalsIgnoreCase(scheme)
                    && parsed.getHost() != null && !parsed.getHost().isBlank()
                    && parsed.getPath() != null && !parsed.getPath().isBlank()) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("Code source must be a valid HTTP(S) or SSH Git URL");
        }
        throw new IllegalArgumentException("Code source must be a valid HTTP(S) or SSH Git URL");
    }

    private static void validateBranch(String branch) {
        boolean invalid = branch.isBlank()
                || branch.length() > 255
                || branch.startsWith("-")
                || branch.startsWith("/")
                || branch.endsWith("/")
                || branch.endsWith(".")
                || branch.equals("@")
                || branch.contains("..")
                || branch.contains("@{")
                || branch.contains("//");
        for (int index = 0; index < branch.length() && !invalid; index++) {
            char character = branch.charAt(index);
            invalid = character <= 32 || character == 127
                    || "~^:?*[\\".indexOf(character) >= 0;
        }
        for (String segment : branch.split("/", -1)) {
            if (segment.startsWith(".") || segment.endsWith(".lock")) {
                invalid = true;
            }
        }
        if (invalid) {
            throw new IllegalArgumentException("Code source branch is invalid");
        }
    }

    private static String diagnostic(String scope, RuntimeException exception) {
        String reason = exception.getMessage();
        if (reason == null || reason.isBlank()) {
            reason = exception.getClass().getSimpleName();
        }
        String message = WHITESPACE.matcher(reason.replaceAll("\\u001B\\[[0-9;?]*[ -/]*[@-~]", " "))
                .replaceAll(" ")
                .trim();
        String combined = scope.toLowerCase(Locale.ROOT) + ": " + message;
        return combined.length() <= MAX_DIAGNOSTIC_LENGTH
                ? combined
                : combined.substring(0, MAX_DIAGNOSTIC_LENGTH - 1) + "…";
    }

    private record Queued(
            Long jobId,
            CodeAnalysisJobView job,
            String url,
            String branch,
            String credential) {
    }
}
