package io.tidecheck.mapper;

import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.Repository;
import io.tidecheck.domain.Schedule;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService.ImageView;
import io.tidecheck.repository.RepositoryService;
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

    JobView toJobView(ScanJob job);

    ScheduleView toScheduleView(Schedule schedule);

    @Mapping(target = "credentialFingerprint", expression = "java(fingerprint(repository, cipher))")
    RepositoryService.RepositoryView toRepositoryView(
            Repository repository, @Context CredentialCipher cipher);

    default String fingerprint(Repository repository, CredentialCipher cipher) {
        return repository.credentialsEncrypted == null
                ? null
                : cipher.fingerprint(repository.credentialsEncrypted);
    }
}
