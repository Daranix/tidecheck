package io.tidecheck.image;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.Image;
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
            Long id,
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

    public List<ImageView> list() {
        List<Image> images = Image.find(
                        "status", Sort.by("createdAt").descending(), Image.Status.ACTIVE)
                .list();
        return images.stream().map(mapper::toImageView).toList();
    }

    public Optional<ImageView> find(Long id) {
        Image image = Image.findById(id);
        return Optional.ofNullable(image).map(mapper::toImageView);
    }

    public Optional<Image> findEntity(Long id) {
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
        ImageFetcher.Result result = fetcher.fetch(reference, architecture);
        return QuarkusTransaction.requiringNew().call(() -> {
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
    public boolean delete(Long id) {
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
