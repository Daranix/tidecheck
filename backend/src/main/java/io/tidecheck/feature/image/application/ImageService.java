package io.tidecheck.feature.image.application;

import java.util.UUID;
import io.tidecheck.feature.image.ports.out.ImageFetcher;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.mapper.EntityMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ImageService {

    private final ImageFetcher fetcher;
    private final EntityMapper mapper;

    public record ImageView(
            UUID id,
            String reference,
            String digest,
            Image.SourceType sourceType,
            String architecture,
            Long sizeBytes,
            Image.Status status,
            Instant createdAt) {
    }

    public record RegisterImage(
            @NotBlank(message = "Image reference is required") @Size(max = 512) String reference,
            @Size(max = 16) String architecture) {
    }

    private static Sort resolveSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "name", "reference" -> "reference";
            case "source" -> "sourceType";
            case "arch" -> "architecture";
            case "digest" -> "digest";
            case "size" -> "sizeBytes";
            case "created" -> "createdAt";
            default -> "createdAt";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        return Sort.by(field, direction);
    }

    public List<ImageView> list() {
        return list(null, null, null, null);
    }

    public List<ImageView> list(String sortBy, String sortDir, Integer page, Integer size) {
        List<Image> images = Image.find("status", resolveSort(sortBy, sortDir), Image.Status.ACTIVE)
                .list();
        return images.stream().map(mapper::toImageView).toList();
    }

    public PageView<ImageView> listPage(String sortBy, String sortDir, Integer page, Integer size) {
        return listPage(sortBy, sortDir, page, size, null);
    }

    public PageView<ImageView> listPage(
            String sortBy,
            String sortDir,
            Integer page,
            Integer size,
            UUID registryId) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        PanacheQuery<Image> query;
        if (registryId != null) {
            ContainerRegistry registry = ContainerRegistry.findById(registryId);
            String prefix = registryPrefix(registry);
            query = prefix == null
                    ? Image.find("id < 0")
                    : Image.find(
                            "lower(reference) like ?1 and status = ?2",
                            resolveSort(sortBy, sortDir),
                            prefix.toLowerCase() + "%",
                            Image.Status.ACTIVE);
        } else {
            query = Image.find(
                    "status", resolveSort(sortBy, sortDir), Image.Status.ACTIVE);
        }
        long totalItems = query.count();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        List<ImageView> items = query.page(Page.of(effectivePage - 1, resolvedSize))
                .list()
                .stream()
                .map(mapper::toImageView)
                .toList();
        return PageView.of(items, totalItems, effectivePage, resolvedSize);
    }

    private static String registryPrefix(ContainerRegistry registry) {
        if (registry == null || registry.url == null) return null;
        String raw = registry.url.trim()
                .replaceFirst("^https?://", "")
                .replaceAll("/+$", "");
        if (registry.registryType == ContainerRegistry.RegistryType.DOCKER_HUB) {
            String[] parts = raw.split("/");
            return parts.length > 1 ? parts[parts.length - 1] + "/" : "";
        }
        int slash = raw.indexOf('/');
        return slash >= 0 ? raw.substring(0, slash) : raw;
    }

    public Optional<ImageView> find(UUID id) {
        Image image = Image.findById(id);
        return Optional.ofNullable(image).map(mapper::toImageView);
    }

    /**
     * Loads the entity for the scan executor, which runs on a scheduler thread where no
     * request context (and therefore no Hibernate session) is active.
     */
    @Transactional
    public Optional<Image> findEntity(UUID id) {
        Image image = Image.findById(id);
        return Optional.ofNullable(image);
    }

    public ImageView register(RegisterImage request) {
        if (request == null || request.reference() == null || request.reference().isBlank()) {
            throw new IllegalArgumentException("Image reference is required");
        }
        String reference = request.reference().trim();
        String architecture = normalizeArchitecture(request.architecture());
        // Fetch metadata outside the DB transaction so remote registry I/O does not pin a JDBC connection.
        ImageFetcher.Result result;
        try {
            result = fetcher.fetch(reference, architecture);
        } catch (RuntimeException ignored) {
            result = new ImageFetcher.Result(null, -1L);
        }
        return persistRegistryImage(reference, architecture, result);
    }

    @Transactional
    public ImageView registerDiscovered(String reference, String architecture) {
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("Image reference is required");
        }
        return persistRegistryImage(
                reference.trim(),
                normalizeArchitecture(architecture),
                new ImageFetcher.Result(null, -1L));
    }

    private ImageView persistRegistryImage(
            String reference, String architecture, ImageFetcher.Result result) {
        return QuarkusTransaction.joiningExisting().call(() -> {
            Optional<Image> existing = Image.<Image>find("reference", reference)
                    .firstResultOptional();
            if (existing.isPresent()) {
                Image found = existing.get();
                if (found.status == Image.Status.DELETED) {
                    found.status = Image.Status.ACTIVE;
                    found.architecture = architecture;
                    found.updatedAt = Instant.now();
                }
                return mapper.toImageView(found);
            }
            Image image = new Image();
            image.reference = reference;
            image.digest = result.digest();
            image.sourceType = Image.SourceType.REGISTRY;
            image.architecture = architecture;
            image.sizeBytes = result.sizeBytes() < 0 ? null : result.sizeBytes();
            image.persist();
            return mapper.toImageView(image);
        });
    }

    public ImageView importArchive(Path archive, String requestedReference, String architecture) {
        if (archive == null) {
            throw new IllegalArgumentException("Archive file is required");
        }
        String normalizedArchitecture = normalizeArchitecture(architecture);
        ImageFetcher.Result result = fetcher.importArchive(archive, normalizedArchitecture);
        String resolvedReference = requestedReference != null && !requestedReference.isBlank()
                ? requestedReference.trim()
                : archive.getFileName().toString();
        return QuarkusTransaction.requiringNew().call(() -> {
            Image image = new Image();
            image.reference = resolvedReference;
            image.digest = result.digest();
            image.sourceType = Image.SourceType.ARCHIVE;
            image.architecture = normalizedArchitecture;
            image.sizeBytes = result.sizeBytes();
            image.persist();
            return mapper.toImageView(image);
        });
    }

    @Transactional
    public boolean delete(UUID id) {
        Image image = Image.findById(id);
        if (image == null) {
            return false;
        }
        image.status = Image.Status.DELETED;
        image.updatedAt = Instant.now();
        return true;
    }

    public static String normalizeArchitecture(String value) {
        String architecture = Optional.ofNullable(value)
                .filter(v -> !v.isBlank())
                .orElse("amd64")
                .trim()
                .toLowerCase();
        if (!"amd64".equals(architecture) && !"arm64".equals(architecture)) {
            throw new IllegalArgumentException("Unsupported architecture: " + value);
        }
        return architecture;
    }
}
