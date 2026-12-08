package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.insights.AnalysisInventory;
import io.tidecheck.feature.codeanalysis.domain.insights.Snapshot;

import io.tidecheck.feature.codeanalysis.domain.inventory.SourceInventory;
import io.tidecheck.feature.codeanalysis.domain.inventory.FileStats;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.JobView;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.codeanalysis.ports.out.SourceCheckoutPort;
import io.tidecheck.feature.codeanalysis.ports.out.StaticAnalyzerPort;
import io.tidecheck.feature.codeanalysis.adapters.out.SemgrepAdapter;
import io.tidecheck.feature.codeanalysis.adapters.out.GitSourceCheckout;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Page;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.CodeAnalysisFile;
import io.tidecheck.domain.CodeAnalysisFileContent;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.Finding;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeAnalysisService {

    private static final int MAX_DIAGNOSTIC_LENGTH = 500;

    /** Upper bound for the source stored per flagged file, and for the whole run. */
    private static final int MAX_STORED_FILE_CHARS = 256 * 1024;

    private static final int MAX_STORED_CHARS_PER_JOB = 8 * 1024 * 1024;
    private static final int MAX_PATH_LENGTH = 2048;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /**
     * Runs analyses off the request thread. Instance-scoped on purpose: the bean owns the executor
     * so CDI destroys it exactly once, and a shutdown interrupts in-flight work instead of leaving
     * it running against a stale classloader (dev-mode reload) or leaving jobs stuck in RUNNING.
     */
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    private final SourceCheckoutPort checkout;
    private final StaticAnalyzerPort semgrep;
    private final CodeRepositoryService codeRepositoryService;
    private final CodeAnalysisInsights insights;

    public record CodeAnalysisJobView(
            UUID id,
            CodeAnalysisJob.Status status,
            String branch,
            String commit,
            Instant startedAt,
            Instant finishedAt,
            String errorMessage,
            Map<String, Integer> findingCounts) {
    }

    public record CodeAnalysisFindingView(
            UUID id,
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

    /** A whole flagged file plus the run's findings for it, so the UI can mark the lines. */
    public record CodeAnalysisFileView(
            String path,
            String language,
            int lineCount,
            String content,
            boolean truncated,
            List<CodeAnalysisFindingView> findings) {
    }

    /** How many finished runs a clear operation removed. */
    public record OldAnalysesView(long deleted) {
    }

    /**
     * Everything the repository page shows about the analysed source: the newest run regardless of
     * status, the newest completed run that produced the inventory, and that inventory itself.
     */
    public record CodeAnalysisSummaryView(
            CodeAnalysisJobView latestJob,
            CodeAnalysisJobView job,
            AnalysisInventory inventory) {
    }

    public CodeAnalysisSummaryView summary(UUID codeRepositoryId) {
        CodeAnalysisJob latest = insights.latest(codeRepositoryId);
        Snapshot completed = insights.completedSummary(codeRepositoryId);
        return new CodeAnalysisSummaryView(
                latest == null
                        ? null
                        : jobView(latest, insights.tally(latest.id).bySeverity()),
                completed == null
                        ? null
                        : jobView(completed.job(), completed.tally().bySeverity()),
                completed == null ? null : completed.inventory());
    }

    public CodeAnalysisJobView start(UUID codeRepositoryId) {
        Queued queued = QuarkusTransaction.requiringNew()
                .call(() -> createQueued(codeRepositoryId));
        workers.execute(() -> execute(queued));
        return queued.job();
    }

    /**
     * Stops accepting work and interrupts in-flight analyses. {@link #execute} maps the interrupt to
     * a FAILED job with an "interrupted" stage, so a deploy does not leave jobs in RUNNING.
     */
    @PreDestroy
    void shutdown() {
        workers.shutdownNow();
    }

    public PageView<CodeAnalysisJobView> list(
            UUID codeRepositoryId, Integer page, Integer size) {
        return QuarkusTransaction.requiringNew().call(() -> {
            int resolvedPage = PageView.normalizePage(page);
            int resolvedSize = PageView.normalizeSize(size);
            String order = "codeRepositoryId = ?1 order by createdAt desc, id desc";
            var query = CodeAnalysisJob.find(order, codeRepositoryId)
                    .page(Page.of(resolvedPage - 1, resolvedSize));
            long totalItems = CodeAnalysisJob.count("codeRepositoryId", codeRepositoryId);
            int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
            int effectivePage = Math.min(resolvedPage, totalPages);
            List<CodeAnalysisJob> jobs = effectivePage == resolvedPage
                    ? query.list()
                    : CodeAnalysisJob.find(order, codeRepositoryId)
                            .page(Page.of(effectivePage - 1, resolvedSize))
                            .list();
            return PageView.of(jobViews(jobs), totalItems, effectivePage, resolvedSize);
        });
    }

    public CodeAnalysisDetailView find(UUID codeRepositoryId, UUID jobId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            CodeAnalysisJob job = CodeAnalysisJob.find(
                    "id = ?1 and codeRepositoryId = ?2", jobId, codeRepositoryId).firstResult();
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

    /**
     * The stored source of one flagged file together with the findings that touch it. Returns
     * {@code null} when the job does not belong to the repository or the file was never stored,
     * which is the case for files without findings.
     */
    public CodeAnalysisFileView fileContent(UUID codeRepositoryId, UUID jobId, String path) {
        if (path == null || path.isBlank() || path.length() > MAX_PATH_LENGTH) {
            return null;
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            CodeAnalysisJob job = CodeAnalysisJob.find(
                    "id = ?1 and codeRepositoryId = ?2", jobId, codeRepositoryId).firstResult();
            if (job == null) {
                return null;
            }
            CodeAnalysisFileContent content = CodeAnalysisFileContent.find(
                    "jobId = ?1 and filePath = ?2", jobId, path).firstResult();
            if (content == null) {
                return null;
            }
            CodeAnalysisFile file = CodeAnalysisFile.find(
                    "jobId = ?1 and filePath = ?2", jobId, path).firstResult();
            List<CodeAnalysisFinding> findings = CodeAnalysisFinding.find(
                    "jobId = ?1 and filePath = ?2 order by startLine, id", jobId, path).list();
            String language = file != null && file.language != null
                    ? file.language
                    : CodeInventory.languageOf(Path.of(path));
            return new CodeAnalysisFileView(
                    path,
                    language == null ? "Text" : language,
                    file == null || file.lineCount == null ? 0 : file.lineCount,
                    content.content,
                    content.truncated,
                    findings.stream().map(CodeAnalysisService::findingView).toList());
        });
    }

    /**
     * Removes every finished analysis except the newest completed one, which keeps the report and
     * inventory the repository page shows. In-flight runs are never touched, and each removed run
     * takes its findings, inventory listing and stored source with it.
     */
    public int deleteOld(UUID codeRepositoryId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            List<CodeAnalysisJob> jobs = CodeAnalysisJob.find(
                    "codeRepositoryId = ?1 order by createdAt desc, id desc", codeRepositoryId).list();
            UUID keepId = jobs.stream()
                    .filter(job -> job.status == CodeAnalysisJob.Status.COMPLETED)
                    .map(job -> job.id)
                    .findFirst()
                    .orElse(null);
            List<UUID> removable = jobs.stream()
                    .filter(job -> job.status == CodeAnalysisJob.Status.COMPLETED
                            || job.status == CodeAnalysisJob.Status.FAILED)
                    .map(job -> job.id)
                    .filter(id -> !id.equals(keepId))
                    .toList();
            if (removable.isEmpty()) {
                return 0;
            }
            CodeAnalysisFinding.delete("jobId in ?1", removable);
            CodeAnalysisFile.delete("jobId in ?1", removable);
            CodeAnalysisFileContent.delete("jobId in ?1", removable);
            CodeAnalysisJob.delete("id in ?1", removable);
            return removable.size();
        });
    }

    private Queued createQueued(UUID codeRepositoryId) {
        CodeRepository repository = CodeRepository.findById(codeRepositoryId);
        if (repository == null) {
            throw new IllegalArgumentException("Code repository not found");
        }
        String url = repository.gitUrl;
        String branch = repository.branch == null || repository.branch.isBlank()
                ? "main"
                : repository.branch.trim();
        CodeRepositoryService.validateGitUrl(url);
        CodeRepositoryService.validateBranch(branch);

        String credential = codeRepositoryService.decryptedCredential(repository);
        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = codeRepositoryId;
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
        try (SourceCheckoutPort.Checkout source =
                checkout.checkout(queued.url(), queued.branch(), queued.credential())) {
            stage = "inventory";
            SourceInventory inventory = CodeInventory.scan(source.directory());
            stage = "semgrep";
            List<StaticAnalyzerPort.Finding> results = semgrep.run(source.directory());
            List<StoredFile> storedFiles = storeSourceFiles(source.directory(), results);
            String commit = source.commit();
            updateJob(queued.jobId(), job -> {
                job.commit = commit;
                job.fileCount = inventory.fileCount();
                job.lineCount = inventory.lineCount();
                for (FileStats file : inventory.files()) {
                    CodeAnalysisFile entity = new CodeAnalysisFile();
                    entity.jobId = job.id;
                    entity.filePath = file.path();
                    entity.language = file.language();
                    entity.lineCount = file.lines();
                    entity.persist();
                }
                for (StaticAnalyzerPort.Finding result : results) {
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
                for (StoredFile stored : storedFiles) {
                    CodeAnalysisFileContent content = new CodeAnalysisFileContent();
                    content.jobId = job.id;
                    content.filePath = stored.path();
                    content.content = stored.content();
                    content.truncated = stored.truncated();
                    content.persist();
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

    /**
     * Reads the source of every flagged file while the checkout still exists, so the UI can open a
     * whole file later. Reads are capped per file and per run; files that cannot be read are simply
     * absent, and a file without stored source is not offered for opening.
     */
    private static List<StoredFile> storeSourceFiles(
            Path directory, List<StaticAnalyzerPort.Finding> results) {
        Set<String> flaggedPaths = new LinkedHashSet<>();
        for (StaticAnalyzerPort.Finding result : results) {
            flaggedPaths.add(result.filePath());
        }
        int budget = MAX_STORED_CHARS_PER_JOB;
        List<StoredFile> stored = new ArrayList<>();
        for (String path : flaggedPaths) {
            if (budget <= 0) {
                break;
            }
            CodeSourceFiles.Content content =
                    CodeSourceFiles.read(directory, path, Math.min(MAX_STORED_FILE_CHARS, budget));
            if (content == null) {
                continue;
            }
            stored.add(new StoredFile(path, content.text(), content.truncated()));
            budget -= content.text().length();
        }
        return List.copyOf(stored);
    }

    private static void updateJob(UUID jobId, java.util.function.Consumer<CodeAnalysisJob> update) {        QuarkusTransaction.requiringNew().run(() -> {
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
        List<UUID> ids = jobs.stream().map(job -> job.id).toList();
        List<CodeAnalysisFinding> findings = CodeAnalysisFinding.list("jobId in ?1", ids);
        Map<UUID, List<CodeAnalysisFinding>> byJob = new HashMap<>();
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
            UUID jobId,
            CodeAnalysisJobView job,
            String url,
            String branch,
            String credential) {
    }

    private record StoredFile(String path, String content, boolean truncated) {
    }
}
