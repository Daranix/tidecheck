package io.tidecheck.feature.registry.application;

import java.util.UUID;
import io.tidecheck.feature.registry.ports.out.RegistryAdapter;
import io.tidecheck.feature.registry.ports.out.RegistryValidatorPort;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.mapper.EntityMapper;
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
public class ContainerRegistryService {

    private final CredentialCipher cipher;
    private final EntityMapper mapper;
    private final RegistryValidatorPort RegistryValidatorPort;

    public record ContainerRegistryView(
            UUID id,
            String name,
            String url,
            ContainerRegistry.RegistryType registryType,
            String credentialFingerprint,
            java.time.Instant createdAt) {
    }

    public record CreateContainerRegistry(
            @NotBlank(message = "Registry name is required") @Size(max = 120) String name,
            @NotBlank(message = "Registry URL is required") @Size(max = 512) String url,
            ContainerRegistry.RegistryType registryType,
            @Size(max = 2048) String credential,
            Boolean clearCredential) {
    }

    public record ValidationView(boolean valid, String message, String credentialFingerprint) {
    }

    private static Sort resolveSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "name" -> "name";
            case "type" -> "registryType";
            case "url" -> "url";
            case "created" -> "createdAt";
            default -> "createdAt";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        return Sort.by(field, direction);
    }

    public List<ContainerRegistryView> list() {
        return list(null, null);
    }

    public List<ContainerRegistryView> list(String sortBy, String sortDir) {
        List<ContainerRegistry> registries =
                ContainerRegistry.<ContainerRegistry>findAll(resolveSort(sortBy, sortDir)).list();
        return registries.stream()
                .map(registry -> mapper.toContainerRegistryView(registry, cipher))
                .toList();
    }

    public PageView<ContainerRegistryView> listPage(
            String sortBy, String sortDir, Integer page, Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        PanacheQuery<ContainerRegistry> query =
                ContainerRegistry.<ContainerRegistry>findAll(resolveSort(sortBy, sortDir));
        long totalItems = query.count();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        List<ContainerRegistryView> items = query.page(Page.of(effectivePage - 1, resolvedSize))
                .list()
                .stream()
                .map(registry -> mapper.toContainerRegistryView(registry, cipher))
                .toList();
        return PageView.of(items, totalItems, effectivePage, resolvedSize);
    }

    public Optional<ContainerRegistryView> find(UUID id) {
        ContainerRegistry registry = ContainerRegistry.<ContainerRegistry>findById(id);
        return Optional.ofNullable(registry)
                .map(value -> mapper.toContainerRegistryView(value, cipher));
    }

    @Transactional
    public ContainerRegistryView create(CreateContainerRegistry request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Registry name is required");
        }
        String name = request.name().trim();
        String url = validateUrl(request.url());
        if (ContainerRegistry.find("name", name).count() > 0) {
            throw new IllegalArgumentException("Registry name already exists: " + name);
        }
        ContainerRegistry registry = new ContainerRegistry();
        registry.name = name;
        registry.url = url;
        registry.registryType = Optional.ofNullable(request.registryType())
                .orElse(ContainerRegistry.RegistryType.GENERIC);
        if (request.credential() != null && !request.credential().isBlank()) {
            registry.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        registry.persist();
        return mapper.toContainerRegistryView(registry, cipher);
    }

    @Transactional
    public boolean delete(UUID id) {
        return ContainerRegistry.deleteById(id);
    }

    @Transactional
    public Optional<ContainerRegistryView> update(UUID id, CreateContainerRegistry request) {
        if (request == null) {
            throw new IllegalArgumentException("Registry payload is required");
        }
        ContainerRegistry registry = ContainerRegistry.<ContainerRegistry>findById(id);
        if (registry == null) {
            return Optional.empty();
        }
        registry.url = validateUrl(request.url());
        registry.registryType = Optional.ofNullable(request.registryType())
                .orElse(ContainerRegistry.RegistryType.GENERIC);
        if (Boolean.TRUE.equals(request.clearCredential())) {
            registry.credentialsEncrypted = null;
        } else if (request.credential() != null && !request.credential().isBlank()) {
            registry.credentialsEncrypted = cipher.encrypt(
                    request.credential().getBytes(StandardCharsets.UTF_8));
        }
        registry.updatedAt = java.time.Instant.now();
        return Optional.of(mapper.toContainerRegistryView(registry, cipher));
    }

    /** Validates configuration and decryptability; never returns the stored secret. */
    public Optional<ValidationView> validate(UUID id) {
        ContainerRegistry registry = ContainerRegistry.<ContainerRegistry>findById(id);
        if (registry == null) {
            return Optional.empty();
        }
        String credential = null;
        try {
            if (registry.credentialsEncrypted != null) {
                credential = new String(cipher.decrypt(registry.credentialsEncrypted),
                        StandardCharsets.UTF_8);
            }
        } catch (RuntimeException exception) {
            return Optional.of(new ValidationView(false,
                    "Invalid configuration: " + exception.getMessage(), null));
        }
        RegistryAdapter adapter = RegistryValidatorPort.get(registry.registryType)
                .orElseThrow(() -> new IllegalStateException(
                        "No registry adapter for " + registry.registryType));
        RegistryAdapter.Validation result = adapter.validate(registry.url, credential);
        String fingerprint = registry.credentialsEncrypted == null
                ? null
                : cipher.fingerprint(registry.credentialsEncrypted);
        return Optional.of(new ValidationView(result.valid(), result.message(), fingerprint));
    }

    public byte[] decryptedCredential(UUID id) {
        ContainerRegistry registry = ContainerRegistry.<ContainerRegistry>findById(id);
        if (registry == null || registry.credentialsEncrypted == null) {
            return new byte[0];
        }
        return cipher.decrypt(registry.credentialsEncrypted);
    }

    private static String validateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Registry URL is required");
        }
        String trimmed = rawUrl.trim();
        try {
            URI parsed = URI.create(trimmed);
            String scheme = parsed.getScheme();
            if (scheme == null
                    || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
                    || parsed.getHost() == null || parsed.getHost().isBlank()) {
                throw new IllegalArgumentException("Registry URL must be a valid http(s) URL");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Registry URL must be a valid http(s) URL", exception);
        }
        return trimmed;
    }
}
