package io.tidecheck.image;

import io.tidecheck.domain.Image;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ImageService {

    private final ImageFetcher fetcher;

    @Inject
    public ImageService(ImageFetcher fetcher) {
        this.fetcher = fetcher;
    }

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

    public record RegisterImage(String reference, String architecture) {
    }

    public List<ImageView> list() {
        List<Image> images = Image.find(
                "status", Image.Status.ACTIVE, io.quarkus.panache.common.Sort.by("createdAt").descending())
                .list();
        return images.stream().map(this::toView).toList();
    }

    public Optional<ImageView> find(Long id) {
        Image image = Image.findById(id);
        return Optional.ofNullable(image).map(this::toView);
    }

    public Optional<Image> findEntity(Long id) {
        Image image = Image.findById(id);
        return Optional.ofNullable(image);
    }

    @Transactional
    public ImageView register(RegisterImage request) {
        String architecture = normalizeArchitecture(request.architecture());
        ImageFetcher.Result result = fetcher.fetch(request.reference(), architecture);
        Image image = new Image();
        image.reference = request.reference();
        image.digest = result.digest();
        image.sourceType = Image.SourceType.REGISTRY;
        image.architecture = architecture;
        image.sizeBytes = result.sizeBytes() < 0 ? null : result.sizeBytes();
        image.persist();
        return toView(image);
    }

    @Transactional
    public ImageView importArchive(Path archive, String requestedReference, String architecture) {
        String normalizedArchitecture = normalizeArchitecture(architecture);
        ImageFetcher.Result result = fetcher.importArchive(archive, normalizedArchitecture);
        Image image = new Image();
        image.reference = Optional.ofNullable(requestedReference).orElseGet(archive::toString);
        image.digest = result.digest();
        image.sourceType = Image.SourceType.ARCHIVE;
        image.architecture = normalizedArchitecture;
        image.sizeBytes = result.sizeBytes();
        image.persist();
        return toView(image);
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
        String architecture = Optional.ofNullable(value).orElse("amd64").toLowerCase();
        if (!"amd64".equals(architecture) && !"arm64".equals(architecture)) {
            throw new IllegalArgumentException("Unsupported architecture: " + value);
        }
        return architecture;
    }

    private ImageView toView(Image image) {
        return new ImageView(
                image.id,
                image.reference,
                image.digest,
                image.sourceType,
                image.architecture,
                image.sizeBytes,
                image.status,
                image.createdAt);
    }
}
