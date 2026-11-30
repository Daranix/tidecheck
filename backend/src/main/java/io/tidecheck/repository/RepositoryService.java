package io.tidecheck.repository;

import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Repository;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.registry.RegistryAdapter;
import io.tidecheck.registry.RegistryAdapters;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class RepositoryService {

    private final CredentialCipher cipher;
    private final EntityMapper mapper;
    private final RegistryAdapters registryAdapters;

    public record RepositoryView(
            Long id,
            String name,
            String url,
            Repository.RepositoryType repositoryType,
            String credentialFingerprint,
            String codeSourceUrl,
            String codeSourceBranch,
            boolean codeSourceConfigured,
            java.time.Instant createdAt) {
    }

    public record CreateRepository(
            @NotBlank(message = "Repository name is required") @Size(max = 120) String name,
            @NotBlank(message = "Repository URL is required") @Size(max = 512) String url,
            Repository.RepositoryType repositoryType,
            @Size(max = 2048) String credential,
            Boolean clearCredential,
            @Size(max = 2048) String codeSourceUrl,
            @Size(max = 255) String codeSourceBranch,
            @Size(max = 2048) String codeCredential,
            Boolean clearCodeCredential) {
    }

    public record CodeSourceUpdate(
            @Size(max = 2048) String codeSourceUrl,
            @Size(max = 255) String codeSourceBranch,
            @Size(max = 2048) String codeCredential,
            Boolean clearCodeCredential) {
    }

    public record ValidationView(boolean valid, String message, String credentialFingerprint) {
    }

    private static Sort resolveSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "name" -> "name";
            case "type" -> "repositoryType";
            case "url" -> "url";
            case "created" -> "createdAt";
            default -> "createdAt";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        return Sort.by(field, direction);
    }

    public List<RepositoryView> list() {
        return list(null, null);
    }

    public List<RepositoryView> list(String sortBy, String sortDir) {
        List<Repository> repositories = Repository.findAll(resolveSort(sortBy, sortDir)).list();
        return repositories.stream()
                .map(repository -> mapper.toRepositoryView(repository, cipher))
                .toList();
    }

    public PageView<RepositoryView> listPage(
            String sortBy, String sortDir, Integer page, Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        PanacheQuery<Repository> query = Repository.findAll(resolveSort(sortBy, sortDir));
        long totalItems = query.count();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        List<RepositoryView> items = query.page(Page.of(effectivePage - 1, resolvedSize))
                .list()
                .stream()
                .map(repository -> mapper.toRepositoryView(repository, cipher))
                .toList();
        return PageView.of(items, totalItems, effectivePage, resolvedSize);
    }

    public Optional<RepositoryView> find(Long id) {
        Repository repository = Repository.findById(id);
        return Optional.ofNullable(repository)
                .map(value -> mapper.toRepositoryView(value, cipher));
    }

    @Transactional
    public RepositoryView create(CreateRepository request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Repository name is required");
        }
        String name = request.name().trim();
        String url = validateUrl(request.url());
        if (Repository.find("name", name).count() > 0) {
            throw new IllegalArgumentException("Repository name already exists: " + name);
        }
        Repository repository = new Repository();
        repository.name = name;
        repository.url = url;
        repository.repositoryType = Optional.ofNullable(request.repositoryType())
                .orElse(Repository.RepositoryType.GENERIC);
        if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        applyCodeSource(repository, request.codeSourceUrl(),
                request.codeSourceBranch(), request.codeCredential(),
                request.clearCodeCredential());
        repository.persist();
        return mapper.toRepositoryView(repository, cipher);
    }

    @Transactional
    public boolean delete(Long id) {
        return Repository.deleteById(id);
    }

    @Transactional
    public Optional<RepositoryView> update(Long id, CreateRepository request) {
        if (request == null) {
            throw new IllegalArgumentException("Repository payload is required");
        }
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        repository.url = validateUrl(request.url());
        repository.repositoryType = Optional.ofNullable(request.repositoryType())
                .orElse(Repository.RepositoryType.GENERIC);
        if (Boolean.TRUE.equals(request.clearCredential())) {
            repository.credentialsEncrypted = null;
        } else if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        applyCodeSource(repository, request.codeSourceUrl(),
                request.codeSourceBranch(), request.codeCredential(),
                request.clearCodeCredential());
        repository.updatedAt = java.time.Instant.now();
        return Optional.of(mapper.toRepositoryView(repository, cipher));
    }

    @Transactional
    public Optional<RepositoryView> updateCodeSource(Long id, CodeSourceUpdate request) {
        if (request == null) {
            throw new IllegalArgumentException("Code source payload is required");
        }
        if (request.codeSourceUrl() == null || request.codeSourceUrl().isBlank()) {
            throw new IllegalArgumentException("Code source Git URL is required");
        }
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        applyCodeSource(repository, request.codeSourceUrl(),
                request.codeSourceBranch(), request.codeCredential(),
                request.clearCodeCredential());
        repository.updatedAt = java.time.Instant.now();
        return Optional.of(mapper.toRepositoryView(repository, cipher));
    }

    /** Validates configuration and decryptability; never returns the stored secret. */
    public Optional<ValidationView> validate(Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        String credential = null;
        try {
            if (repository.credentialsEncrypted != null) {
                credential = new String(cipher.decrypt(repository.credentialsEncrypted),
                        StandardCharsets.UTF_8);
            }
        } catch (RuntimeException exception) {
            return Optional.of(new ValidationView(false,
                    "Invalid configuration: " + exception.getMessage(), null));
        }
        RegistryAdapter adapter = registryAdapters.get(repository.repositoryType)
                .orElseThrow(() -> new IllegalStateException(
                        "No registry adapter for " + repository.repositoryType));
        RegistryAdapter.Validation result = adapter.validate(repository.url, credential);
        String fingerprint = repository.credentialsEncrypted == null
                ? null
                : cipher.fingerprint(repository.credentialsEncrypted);
        return Optional.of(new ValidationView(result.valid(), result.message(), fingerprint));
    }

    public byte[] decryptedCredential(Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null || repository.credentialsEncrypted == null) {
            return new byte[0];
        }
        return cipher.decrypt(repository.credentialsEncrypted);
    }

    private void applyCodeSource(
            Repository repository,
            String codeSourceUrl,
            String codeSourceBranch,
            String codeCredential,
            Boolean clearCodeCredential) {
        if (codeSourceUrl != null) {
            String trimmed = codeSourceUrl.trim();
            if (trimmed.isBlank()) {
                repository.codeSourceUrl = null;
            } else {
                repository.codeSourceUrl = validateCodeSourceUrl(trimmed);
            }
        }
        if (codeSourceBranch != null) {
            String trimmedBranch = codeSourceBranch.trim();
            repository.codeSourceBranch = trimmedBranch.isBlank()
                    ? "main"
                    : trimmedBranch;
        } else if (repository.codeSourceBranch == null || repository.codeSourceBranch.isBlank()) {
            repository.codeSourceBranch = "main";
        }
        if (Boolean.TRUE.equals(clearCodeCredential)) {
            repository.codeSourceCredentialsEncrypted = null;
        } else if (codeCredential != null && !codeCredential.isBlank()) {
            repository.codeSourceCredentialsEncrypted = cipher.encrypt(
                    codeCredential.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String validateCodeSourceUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Code source Git URL is required");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.matches("^[^\\s@]+@[^\\s:]+:.+$")) {
            return trimmed;
        }
        try {
            URI parsed = URI.create(trimmed);
            String scheme = parsed.getScheme();
            if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
                if (parsed.getUserInfo() != null
                        || parsed.getHost() == null
                        || parsed.getHost().isBlank()) {
                    throw new IllegalArgumentException("Code source must be a valid HTTP(S) or SSH Git URL");
                }
                return trimmed;
            }
            if ("ssh".equalsIgnoreCase(scheme)
                    && parsed.getHost() != null && !parsed.getHost().isBlank()
                    && parsed.getPath() != null && !parsed.getPath().isBlank()) {
                return trimmed;
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Code source must be a valid HTTP(S) or SSH Git URL", exception);
        }
        throw new IllegalArgumentException("Code source must be a valid HTTP(S) or SSH Git URL");
    }

    private static String validateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Repository URL is required");
        }
        String trimmed = rawUrl.trim();
        try {
            URI parsed = URI.create(trimmed);
            String scheme = parsed.getScheme();
            if (scheme == null
                    || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
                    || parsed.getHost() == null || parsed.getHost().isBlank()) {
                throw new IllegalArgumentException("Repository URL must be a valid http(s) URL");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Repository URL must be a valid http(s) URL", exception);
        }
        return trimmed;
    }
}
