package io.tidecheck.repository;

import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Repository;
import io.tidecheck.mapper.EntityMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class RepositoryService {

    private final CredentialCipher cipher;
    private final EntityMapper mapper;

    public record RepositoryView(
            Long id,
            String name,
            String url,
            Repository.RepositoryType repositoryType,
            String credentialFingerprint,
            java.time.Instant createdAt) {
    }

    public record CreateRepository(
            String name, String url, Repository.RepositoryType repositoryType, String credential) {
    }

    public record ValidationView(boolean valid, String message, String credentialFingerprint) {
    }

    public List<RepositoryView> list() {
        List<Repository> repositories = Repository.listAll();
        return repositories.stream()
                .map(repository -> mapper.toRepositoryView(repository, cipher))
                .toList();
    }

    public Optional<RepositoryView> find(Long id) {
        Repository repository = Repository.findById(id);
        return Optional.ofNullable(repository)
                .map(value -> mapper.toRepositoryView(value, cipher));
    }

    @Transactional
    public RepositoryView create(CreateRepository request) {
        if (Repository.find("name", request.name()).count() > 0) {
            throw new IllegalArgumentException("Repository name already exists: " + request.name());
        }
        Repository repository = new Repository();
        repository.name = request.name();
        repository.url = request.url();
        repository.repositoryType = Optional.ofNullable(request.repositoryType())
                .orElse(Repository.RepositoryType.REGISTRY);
        if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        repository.persist();
        return mapper.toRepositoryView(repository, cipher);
    }

    @Transactional
    public boolean delete(Long id) {
        return Repository.deleteById(id);
    }

    @Transactional
    public Optional<RepositoryView> update(Long id, CreateRepository request) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        repository.url = request.url();
        repository.repositoryType = Optional.ofNullable(request.repositoryType())
                .orElse(Repository.RepositoryType.REGISTRY);
        if (request.credential() != null && !request.credential().isBlank()) {
            repository.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        repository.updatedAt = java.time.Instant.now();
        return Optional.of(mapper.toRepositoryView(repository, cipher));
    }

    /** Validates configuration and decryptability; never returns the stored secret. */
    public Optional<ValidationView> validate(Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null) {
            return Optional.empty();
        }
        String message;
        try {
            java.net.URI uri = java.net.URI.create(repository.url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equals("http") || scheme.equals("https")
                    || scheme.equals("oci"))) {
                message = "Unsupported URL scheme: " + scheme;
            } else {
                if (repository.credentialsEncrypted != null) {
                    cipher.decrypt(repository.credentialsEncrypted);
                    message = "Configuration OK; credential available";
                } else {
                    message = "Configuration OK; anonymous access";
                }
            }
        } catch (RuntimeException exception) {
            message = "Invalid configuration: " + exception.getMessage();
        }
        String fingerprint = repository.credentialsEncrypted == null
                ? null
                : cipher.fingerprint(repository.credentialsEncrypted);
        return Optional.of(new ValidationView(message.startsWith("Configuration OK"), message,
                fingerprint));
    }

    public byte[] decryptedCredential(Long id) {
        Repository repository = Repository.findById(id);
        if (repository == null || repository.credentialsEncrypted == null) {
            return new byte[0];
        }
        return cipher.decrypt(repository.credentialsEncrypted);
    }
}
