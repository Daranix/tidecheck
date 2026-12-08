package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.insights.Snapshot;

import java.util.UUID;
import io.tidecheck.feature.codeanalysis.ports.out.GitRemotePort;
import io.tidecheck.feature.codeanalysis.adapters.out.GitRemoteInspector;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class CodeRepositoryService {

    private final CredentialCipher cipher;
    private final GitRemotePort gitRemoteInspector;
    private final CodeAnalysisInsights insights;

    /** Vulnerability summary of the newest completed analysis, absent until one succeeds. */
    public record LatestAnalysisView(
            UUID jobId,
            CodeAnalysisJob.Status status,
            Instant finishedAt,
            int totalFindings,
            Map<String, Integer> severityCounts) {
    }

    public record CodeRepositoryView(
            UUID id,
            String name,
            String gitUrl,
            String branch,
            String credentialFingerprint,
            Instant createdAt,
            LatestAnalysisView latestAnalysis) {
    }

    /**
     * Payload for the pre-save connectivity check. {@code credential} is the value typed in the
     * form; when it is empty and {@code codeRepositoryId} is given, the stored secret is reused.
     */
    public record GitConnectivityRequest(
            @NotBlank(message = "Git URL is required") @Size(max = 2048) String gitUrl,
            @Size(max = 2048) String credential,
            UUID codeRepositoryId) {
    }

    /** Result of the connectivity check: an unreachable remote is reported, not thrown. */
    public record GitConnectivity(
            String gitUrl,
            boolean reachable,
            String defaultBranch,
            List<String> branches,
            String message) {
    }

    public record CreateCodeRepository(
            @NotBlank(message = "Code repository name is required") @Size(max = 120) String name,
            @NotBlank(message = "Git URL is required") @Size(max = 2048) String gitUrl,
            @Size(max = 255) String branch,
            @Size(max = 2048) String credential,
            Boolean clearCredential) {
    }

    private static Sort resolveSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "name" -> "name";
            case "gitUrl" -> "gitUrl";
            case "branch" -> "branch";
            case "created" -> "createdAt";
            default -> "createdAt";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        return Sort.by(field, direction);
    }

    public List<CodeRepositoryView> list() {
        return list(null, null);
    }

    public List<CodeRepositoryView> list(String sortBy, String sortDir) {
        return views(CodeRepository.<CodeRepository>findAll(resolveSort(sortBy, sortDir)).list());
    }

    public PageView<CodeRepositoryView> listPage(
            String sortBy, String sortDir, Integer page, Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        PanacheQuery<CodeRepository> query = CodeRepository.<CodeRepository>findAll(resolveSort(sortBy, sortDir));
        long totalItems = query.count();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        List<CodeRepositoryView> items = views(
                query.page(Page.of(effectivePage - 1, resolvedSize)).list());
        return PageView.of(items, totalItems, effectivePage, resolvedSize);
    }

    public Optional<CodeRepositoryView> find(UUID id) {
        return Optional.ofNullable(CodeRepository.<CodeRepository>findById(id))
                .map(repository -> view(repository,
                        insights.completedSummaries(List.of(repository.id)).get(repository.id)));
    }

    @Transactional
    public CodeRepositoryView create(CreateCodeRepository request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Code repository name is required");
        }
        String name = request.name().trim();
        String gitUrl = validateGitUrl(request.gitUrl());
        String branch = normalizeBranch(request.branch(), null);
        if (CodeRepository.find("name", name).count() > 0) {
            throw new IllegalArgumentException("Code repository name already exists: " + name);
        }
        CodeRepository repository = new CodeRepository();
        repository.name = name;
        repository.gitUrl = gitUrl;
        repository.branch = branch;
        if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        repository.persist();
        return view(repository);
    }

    @Transactional
    public boolean delete(UUID id) {
        return CodeRepository.deleteById(id);
    }

    @Transactional
    public Optional<CodeRepositoryView> update(UUID id, CreateCodeRepository request) {
        if (request == null) {
            throw new IllegalArgumentException("Code repository payload is required");
        }
        CodeRepository repository = CodeRepository.<CodeRepository>findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        repository.gitUrl = validateGitUrl(request.gitUrl());
        repository.branch = normalizeBranch(request.branch(), repository.branch);
        if (Boolean.TRUE.equals(request.clearCredential())) {
            repository.credentialsEncrypted = null;
        } else if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        repository.updatedAt = Instant.now();
        return Optional.of(view(repository));
    }

    /**
     * Proves the remote is reachable with the given (or stored) credential and reports its
     * branches, so a repository is never saved against a branch that does not exist.
     */
    public GitConnectivity checkConnectivity(GitConnectivityRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Connectivity payload is required");
        }
        String gitUrl = validateGitUrl(request.gitUrl());
        try {
            GitRemotePort.RemoteRefs refs =
                    gitRemoteInspector.inspect(gitUrl, resolveProbeCredential(request, gitUrl));
            return new GitConnectivity(gitUrl, true, refs.defaultBranch(), refs.branches(), null);
        } catch (IllegalStateException failure) {
            return new GitConnectivity(gitUrl, false, null, List.of(), failure.getMessage());
        }
    }

    private String resolveProbeCredential(GitConnectivityRequest request, String gitUrl) {
        if (request.credential() != null && !request.credential().isBlank()) {
            return request.credential();
        }
        if (request.codeRepositoryId() == null) {
            return null;
        }
        CodeRepository repository = CodeRepository.<CodeRepository>findById(request.codeRepositoryId());
        if (repository == null) {
            return null;
        }
        // Reuse the stored secret only for the exact remote it belongs to: sending it to a
        // different host would leak the token as an HTTP basic header.
        if (!gitUrl.equals(repository.gitUrl)) {
            return null;
        }
        return decryptedCredential(repository);
    }

    /** Decrypts the stored git credential; never exposed through the API. */
    public String decryptedCredential(CodeRepository repository) {
        if (repository == null || repository.credentialsEncrypted == null) {
            return null;
        }
        return new String(cipher.decrypt(repository.credentialsEncrypted), StandardCharsets.UTF_8);
    }

    private List<CodeRepositoryView> views(List<CodeRepository> repositories) {
        if (repositories.isEmpty()) {
            return List.of();
        }
        Map<UUID, Snapshot> summaries = insights.completedSummaries(
                repositories.stream().map(repository -> repository.id).toList());
        return repositories.stream()
                .map(repository -> view(repository, summaries.get(repository.id)))
                .toList();
    }

    private CodeRepositoryView view(CodeRepository repository) {
        return view(repository, null);
    }

    private CodeRepositoryView view(
            CodeRepository repository, Snapshot latestAnalysis) {
        return new CodeRepositoryView(
                repository.id,
                repository.name,
                repository.gitUrl,
                repository.branch,
                repository.credentialsEncrypted == null
                        ? null
                        : cipher.fingerprint(repository.credentialsEncrypted),
                repository.createdAt,
                latestAnalysis == null
                        ? null
                        : new LatestAnalysisView(
                                latestAnalysis.job().id,
                                latestAnalysis.job().status,
                                latestAnalysis.job().finishedAt,
                                latestAnalysis.tally().total(),
                                latestAnalysis.tally().bySeverity()));
    }

    private static String normalizeBranch(String requested, String current) {
        String branch = requested == null || requested.isBlank()
                ? (current == null || current.isBlank() ? "main" : current)
                : requested.trim();
        validateBranch(branch);
        return branch;
    }

    public static String validateGitUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Git URL is required");
        }
        String url = rawUrl.trim();
        if (url.matches("^[^\\s@]+@[^\\s:]+:.+$")) {
            return url;
        }
        try {
            URI parsed = URI.create(url);
            String scheme = parsed.getScheme();
            if (("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && parsed.getHost() != null
                    && !parsed.getHost().isBlank()
                    && parsed.getUserInfo() == null) {
                return url;
            }
            if ("ssh".equalsIgnoreCase(scheme)
                    && parsed.getHost() != null && !parsed.getHost().isBlank()
                    && parsed.getPath() != null && !parsed.getPath().isBlank()) {
                return url;
            }
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("Git URL must be a valid HTTP(S) or SSH URL");
        }
        throw new IllegalArgumentException("Git URL must be a valid HTTP(S) or SSH URL");
    }

    public static void validateBranch(String branch) {
        boolean invalid = branch == null
                || branch.isBlank()
                || branch.length() > 255
                || branch.startsWith("-")
                || branch.startsWith("/")
                || branch.endsWith("/")
                || branch.endsWith(".")
                || branch.equals("@")
                || branch.contains("..")
                || branch.contains("@{")
                || branch.contains("//");
        for (int index = 0; branch != null && index < branch.length() && !invalid; index++) {
            char character = branch.charAt(index);
            invalid = character <= 32 || character == 127
                    || "~^:?*[\\".indexOf(character) >= 0;
        }
        for (String segment : branch == null ? new String[0] : branch.split("/", -1)) {
            if (segment.startsWith(".") || segment.endsWith(".lock")) {
                invalid = true;
            }
        }
        if (invalid) {
            throw new IllegalArgumentException("Branch is invalid");
        }
    }
}
