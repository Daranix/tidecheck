package io.tidecheck.mapper;

import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.Schedule;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService.ImageView;
import io.tidecheck.registry.ContainerRegistryService;
import io.tidecheck.scan.ScheduleService.ScheduleView;
import io.tidecheck.scan.ScanJobService.JobView;
import io.tidecheck.triage.TriageService.FindingView;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

/** Generated CDI mapper for entity-to-API projections. */
@Mapper(componentModel = MappingConstants.ComponentModel.JAKARTA_CDI)
public interface EntityMapper {

    ImageView toImageView(Image image);

    FindingView toFindingView(Finding finding);

    @Mapping(target = "imageReference", ignore = true)
    JobView toJobView(ScanJob job);

    default JobView toJobView(ScanJob job, String imageReference) {
        if (job == null) {
            return null;
        }
        JobView base = toJobView(job);
        return new JobView(
                base.id(),
                base.imageId(),
                imageReference,
                base.scheduleId(),
                base.status(),
                base.scanners(),
                base.triggeredBy(),
                base.errorMessage(),
                base.createdAt(),
                base.startedAt(),
                base.finishedAt());
    }

    ScheduleView toScheduleView(Schedule schedule);

    @Mapping(target = "credentialFingerprint", expression = "java(fingerprint(registry, cipher))")
    ContainerRegistryService.ContainerRegistryView toContainerRegistryView(
            ContainerRegistry registry, @Context CredentialCipher cipher);

    default String fingerprint(ContainerRegistry registry, CredentialCipher cipher) {
        return registry.credentialsEncrypted == null
                ? null
                : cipher.fingerprint(registry.credentialsEncrypted);
    }
}
