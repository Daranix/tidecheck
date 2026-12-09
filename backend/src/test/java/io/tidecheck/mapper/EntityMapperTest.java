package io.tidecheck.mapper;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.domain.Schedule;
import io.tidecheck.domain.ScanJob;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityMapperTest {

    private final EntityMapper mapper = new EntityMapperImpl();

    @Test
    void mapsImageToView() {
        Image image = new Image();
        image.id = UUID.randomUUID();
        image.reference = "registry.example.com/app:1.0";
        image.digest = "sha256:abc";
        image.sourceType = Image.SourceType.REGISTRY;
        image.architecture = "arm64";
        image.sizeBytes = 42L;
        image.status = Image.Status.ACTIVE;
        image.createdAt = Instant.parse("2026-11-18T10:00:00Z");

        var view = mapper.toImageView(image);

        assertEquals(image.id, view.id());
        assertEquals("registry.example.com/app:1.0", view.reference());
        assertEquals("sha256:abc", view.digest());
        assertEquals(Image.SourceType.REGISTRY, view.sourceType());
        assertEquals("arm64", view.architecture());
        assertEquals(42L, view.sizeBytes());
        assertEquals(Image.Status.ACTIVE, view.status());
        assertEquals(image.createdAt, view.createdAt());
    }

    @Test
    void mapsFindingToView() {
        Finding finding = new Finding();
        finding.id = UUID.randomUUID();
        finding.scanJobId = UUID.randomUUID();
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2026-0001";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.1";
        finding.detail = "example";
        finding.ignored = true;
        finding.note = "accepted risk";
        finding.createdAt = Instant.parse("2026-11-18T10:00:00Z");

        var view = mapper.toFindingView(finding);

        assertEquals(finding.id, view.id());
        assertEquals(finding.scanJobId, view.scanJobId());
        assertEquals("trivy", view.scanner());
        assertEquals("CVE-2026-0001", view.vulnId());
        assertEquals(Finding.Severity.HIGH, view.severity());
        assertEquals("openssl", view.component());
        assertEquals("3.0.1", view.version());
        assertEquals("example", view.detail());
        assertEquals(true, view.ignored());
        assertEquals("accepted risk", view.note());
        assertEquals(finding.createdAt, view.createdAt());
    }

    @Test
    void mapsJobScannersFromArrayToList() {
        ScanJob job = new ScanJob();
        job.id = UUID.randomUUID();
        job.imageId = UUID.randomUUID();
        job.status = ScanJob.Status.RUNNING;
        job.scanners = new String[] {"trivy", "grype"};
        job.triggeredBy = "user";

        var view = mapper.toJobView(job);

        assertEquals(job.id, view.id());
        assertEquals(job.imageId, view.imageId());
        assertNull(view.imageReference());
        assertEquals(ScanJob.Status.RUNNING, view.status());
        assertEquals(List.of("trivy", "grype"), view.scanners());
        assertEquals("user", view.triggeredBy());

        var enriched = mapper.toJobView(job, "alpine:3.20");
        assertEquals("alpine:3.20", enriched.imageReference());
    }

    @Test
    void mapsScheduleScannersFromArrayToList() {
        Schedule schedule = new Schedule();
        schedule.id = UUID.randomUUID();
        schedule.name = "nightly";
        schedule.imageId = UUID.randomUUID();
        schedule.cron = "0 3 * * *";
        schedule.scanners = new String[] {"syft", "dockle"};
        schedule.enabled = true;

        var view = mapper.toScheduleView(schedule);

        assertEquals(schedule.id, view.id());
        assertEquals("nightly", view.name());
        assertEquals("0 3 * * *", view.cron());
        assertEquals(List.of("syft", "dockle"), view.scanners());
        assertEquals(true, view.enabled());
    }

    @Test
    void mapsAllImagesScheduleWithNullImageId() {
        Schedule schedule = new Schedule();
        schedule.id = UUID.randomUUID();
        schedule.name = "all-images";
        schedule.imageId = null;
        schedule.cron = "0 3 * * *";
        schedule.scanners = new String[] {"trivy"};
        schedule.enabled = true;

        var view = mapper.toScheduleView(schedule);

        assertEquals(schedule.id, view.id());
        assertEquals("all-images", view.name());
        assertNull(view.imageId());
    }

    @Test
    void mapsRegistryFingerprintWithoutExposingCredential() {
        CredentialCipher cipher =
                new CredentialCipher("0123456789012345678901234567890123456789");
        ContainerRegistry repository = new ContainerRegistry();
        repository.id = UUID.randomUUID();
        repository.name = "internal";
        repository.url = "https://registry.example.com";
        repository.registryType = ContainerRegistry.RegistryType.DOCKER_HUB;
        repository.credentialsEncrypted =
                cipher.encrypt("secret".getBytes(StandardCharsets.UTF_8));

        var view = mapper.toContainerRegistryView(repository, cipher);

        assertEquals(repository.id, view.id());
        assertEquals("internal", view.name());
        assertEquals(ContainerRegistry.RegistryType.DOCKER_HUB, view.registryType());
        assertEquals(cipher.fingerprint(repository.credentialsEncrypted),
                view.credentialFingerprint());
    }

    @Test
    void mapsAnonymousRegistryToNullFingerprint() {
        CredentialCipher cipher =
                new CredentialCipher("0123456789012345678901234567890123456789");
        ContainerRegistry repository = new ContainerRegistry();
        repository.name = "public";
        repository.url = "https://registry.example.com";

        var view = mapper.toContainerRegistryView(repository, cipher);

        assertNull(view.credentialFingerprint());
    }

    @Test
    void mapsNullSourceToNullView() {
        assertNull(mapper.toImageView(null));
        assertNull(mapper.toFindingView(null));
        assertNull(mapper.toJobView(null));
        assertNull(mapper.toScheduleView(null));
        assertNull(mapper.toContainerRegistryView(null, null));
    }
}
