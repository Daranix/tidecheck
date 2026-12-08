package io.tidecheck.feature.image.adapters.out;

import io.tidecheck.feature.image.ports.out.FetchResult;
import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.image.ports.out.ImageFetcher;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessImageFetcherTest {

    private static final String DIGEST =
            "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @TempDir
    Path tempDir;

    @Test
    void unreachableRegistrySourceSurfacesProcessError() {
        ScannerProcess process = mock(ScannerProcess.class);
        when(process.run(eq("skopeo"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        1, new byte[0], "connection refused".getBytes(StandardCharsets.UTF_8)));
        when(process.run(eq("docker"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        1, new byte[0], "docker unavailable".getBytes(StandardCharsets.UTF_8)));
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");

        IllegalStateException error = assertThrows(
                IllegalStateException.class, () -> fetcher.fetch("registry.invalid/app:1", "amd64"));

        assertTrue(error.getMessage().contains("connection refused"));
        verify(process).run("skopeo", List.of(
                "inspect", "--override-os", "linux", "--override-arch", "amd64", "docker://registry.invalid/app:1"));
    }

    @Test
    void fallsBackToDockerManifestWhenSkopeoFails() {
        ScannerProcess process = mock(ScannerProcess.class);
        when(process.run(eq("skopeo"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        1, new byte[0], "skopeo missing".getBytes(StandardCharsets.UTF_8)));
        when(process.run(eq("docker"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        0,
                        ("{\"manifests\":["
                                + "{\"digest\":\"" + DIGEST + "\",\"platform\":{\"architecture\":\"amd64\",\"os\":\"linux\"}},"
                                + "{\"digest\":\"sha256:ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff\",\"platform\":{\"architecture\":\"arm64\",\"os\":\"linux\"}}"
                                + "]}").getBytes(StandardCharsets.UTF_8),
                        new byte[0]));
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");

        assertEquals(DIGEST, fetcher.fetch("registry/app:1", "amd64").digest());
    }

    @Test
    void fetchExtractsDigestForRequestedArchitecture() {
        ScannerProcess process = mock(ScannerProcess.class);
        when(process.run(eq("skopeo"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        0, ("{\"Digest\":\"" + DIGEST + "\"}").getBytes(StandardCharsets.UTF_8),
                        new byte[0]));
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");

        assertEquals(DIGEST, fetcher.fetch("registry/app:1", "arm64").digest());
        verify(process).run("skopeo", List.of(
                "inspect", "--override-os", "linux", "--override-arch", "arm64", "docker://registry/app:1"));
    }

    @Test
    void missingArchiveIsRejectedBeforeSpawningProcess() {
        ScannerProcess process = mock(ScannerProcess.class);
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");
        Path missing = tempDir.resolve("missing.tar");

        assertThrows(
                IllegalArgumentException.class,
                () -> fetcher.importArchive(missing, "amd64"));
        org.mockito.Mockito.verifyNoInteractions(process);
    }

    @Test
    void archiveImportUsesArchiveSize() throws Exception {
        Path archive = Files.write(tempDir.resolve("image.tar"), new byte[128]);
        ScannerProcess process = mock(ScannerProcess.class);
        when(process.run(eq("skopeo"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        0, ("{\"Digest\":\"" + DIGEST + "\"}").getBytes(StandardCharsets.UTF_8),
                        new byte[0]));
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");

        FetchResult result = fetcher.importArchive(archive, "amd64");

        assertEquals(DIGEST, result.digest());
        assertEquals(128L, result.sizeBytes());
        verify(process).run("skopeo", List.of(
                "inspect", "--override-os", "linux", "--override-arch", "amd64", "docker-archive:" + archive));
    }

    @Test
    void outputWithoutDigestReturnsNullDigest() {
        ScannerProcess process = mock(ScannerProcess.class);
        when(process.run(eq("skopeo"), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new ProcessResult(
                        0, "{}".getBytes(StandardCharsets.UTF_8), new byte[0]));
        ProcessImageFetcher fetcher = new ProcessImageFetcher(process, "skopeo");

        assertNull(fetcher.fetch("registry/app:1", "amd64").digest());
    }
}
