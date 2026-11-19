package io.tidecheck.scan;

import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService;
import io.tidecheck.image.ImageService.ImageView;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.scan.ScanJobService.JobView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Read model joining active images with their latest scan job and job count. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanOverviewService {

    private final ImageService imageService;
    private final ScanJobService jobService;
    private final EntityMapper mapper;

    public record ImageScanOverview(
            Long imageId,
            String reference,
            String architecture,
            Image.SourceType sourceType,
            long scanCount,
            JobView lastJob) {
    }

    public List<ImageScanOverview> list() {
        List<ImageView> images = imageService.list().stream()
                .sorted(Comparator.comparing(ImageView::reference))
                .toList();
        if (images.isEmpty()) {
            return List.of();
        }
        Map<Long, ScanJob> latest = jobService.latestByImage().stream()
                .collect(Collectors.toMap(job -> job.imageId, Function.identity(), (first, second) -> first));
        Map<Long, Long> counts = jobService.countsByImage();
        return images.stream()
                .map(image -> toOverview(image, latest.get(image.id()), counts.getOrDefault(image.id(), 0L)))
                .toList();
    }

    private ImageScanOverview toOverview(ImageView image, ScanJob lastJob, long scanCount) {
        JobView job = lastJob == null ? null : mapper.toJobView(lastJob, image.reference());
        return new ImageScanOverview(
                image.id(),
                image.reference(),
                image.architecture(),
                image.sourceType(),
                scanCount,
                job);
    }
}
