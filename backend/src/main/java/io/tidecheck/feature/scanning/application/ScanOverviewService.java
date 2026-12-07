package io.tidecheck.feature.scanning.application;

import io.tidecheck.domain.UuidValues;
import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.image.application.ImageService.ImageView;
import io.tidecheck.mapper.EntityMapper;
import io.tidecheck.feature.scanning.domain.JobView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Comparator;
import java.util.HashMap;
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
            UUID imageId,
            String reference,
            String architecture,
            Image.SourceType sourceType,
            long scanCount,
            long openFindings,
            long criticalFindings,
            long highFindings,
            JobView lastJob) {
    }

    public List<ImageScanOverview> list() {
        List<ImageView> images = imageService.list().stream()
                .sorted(Comparator.comparing(ImageView::reference))
                .toList();
        if (images.isEmpty()) {
            return List.of();
        }
        Map<UUID, ScanJob> latest = jobService.latestByImage().stream()
                .collect(Collectors.toMap(job -> job.imageId, Function.identity(), (first, second) -> first));
        Map<UUID, Long> counts = jobService.countsByImage();
        Map<UUID, long[]> vulnCounts = openFindingCountsByImage();
        return images.stream()
                .map(image -> toOverview(
                        image,
                        latest.get(image.id()),
                        counts.getOrDefault(image.id(), 0L),
                        vulnCounts.getOrDefault(image.id(), new long[3])))
                .toList();
    }

    private Map<UUID, long[]> openFindingCountsByImage() {
        List<Object[]> findingRows = Finding.getEntityManager()
                .createQuery(
                        "select j.imageId, f.severity, count(f) from Finding f, ScanJob j "
                                + "where f.scanJobId = j.id and f.status = :status group by j.imageId, f.severity",
                        Object[].class)
                .setParameter("status", Finding.Status.OPEN)
                .getResultList();
        Map<UUID, long[]> vulnCounts = new HashMap<>();
        for (Object[] row : findingRows) {
            UUID imgId = row == null || row.length < 3 ? null : UuidValues.from(row[0]);
            if (imgId != null
                    && row[1] instanceof Finding.Severity sev
                    && row[2] instanceof Number cnt) {
                long[] arr = vulnCounts.computeIfAbsent(imgId, k -> new long[3]);
                long c = cnt.longValue();
                arr[0] += c;
                if (sev == Finding.Severity.CRITICAL) arr[1] += c;
                else if (sev == Finding.Severity.HIGH) arr[2] += c;
            }
        }
        return vulnCounts;
    }

    private ImageScanOverview toOverview(
            ImageView image, ScanJob lastJob, long scanCount, long[] vulns) {
        JobView job = lastJob == null ? null : mapper.toJobView(lastJob, image.reference());
        return new ImageScanOverview(
                image.id(),
                image.reference(),
                image.architecture(),
                image.sourceType(),
                scanCount,
                vulns[0],
                vulns[1],
                vulns[2],
                job);
    }
}
