package io.tidecheck.scan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService;
import io.tidecheck.scanner.NormalizedFinding;
import io.tidecheck.scanner.ScanReport;
import io.tidecheck.scanner.ScanTarget;
import io.tidecheck.scanner.Scanner;
import io.tidecheck.scanner.ScannerRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@ApplicationScoped
public class ScanExecutor {

    private final ScannerRegistry registry;
    private final ScanJobService jobService;
    private final FindingService findingService;
    private final ImageService imageService;
    private final ScanLogService logService;
    private final ObjectMapper mapper;
    private final CredentialCipher cipher;
    private final int maxConcurrentJobs;

    public ScanExecutor(
            ScannerRegistry registry,
            ScanJobService jobService,
            FindingService findingService,
            ImageService imageService,
            ScanLogService logService,
            ObjectMapper mapper,
            CredentialCipher cipher) {
        this(registry, jobService, findingService, imageService, logService, mapper, cipher, 5);
    }

    @Inject
    public ScanExecutor(
            ScannerRegistry registry,
            ScanJobService jobService,
            FindingService findingService,
            ImageService imageService,
            ScanLogService logService,
            ObjectMapper mapper,
            CredentialCipher cipher,
            @ConfigProperty(name = "tidecheck.scan.max-concurrent-jobs", defaultValue = "5")
                    int maxConcurrentJobs) {
        this.registry = registry;
        this.jobService = jobService;
        this.findingService = findingService;
        this.imageService = imageService;
        this.logService = logService;
        this.mapper = mapper;
        this.cipher = cipher;
        this.maxConcurrentJobs = Math.max(1, maxConcurrentJobs);
    }

    public int processQueuedJobs() {
        int totalProcessed = 0;
        while (true) {
            List<ScanJob> jobs = jobService.claimQueued(maxConcurrentJobs);
            if (jobs.isEmpty()) {
                return totalProcessed;
            }
            if (jobs.size() == 1) {
                execute(jobs.getFirst());
            } else {
                try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                    List<CompletableFuture<Void>> futures = jobs.stream()
                            .map(job -> CompletableFuture.runAsync(() -> execute(job), pool))
                            .toList();
                    CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                }
            }
            totalProcessed += jobs.size();
        }
    }

    private void execute(ScanJob job) {
        Optional<Image> image = imageService.findEntity(job.imageId);
        if (image.isEmpty()) {
            logService.append(job.id, "ERROR: image not found (id=" + job.imageId + ")");
            jobService.finish(job.id, new byte[0], false, List.of(ScanDiagnostics.sanitize("image not found")));
            return;
        }

        logService.append(job.id, "Starting scan for " + image.get().reference
                + " (" + image.get().architecture + ") with scanners: " + String.join(", ", job.scanners));

        String normalizedReference = normalizeImageReference(image.get().reference);
        ScanTarget target = new ScanTarget(
                normalizedReference,
                image.get().architecture,
                (Path) null,
                resolveRegistryEnvironment(normalizedReference));
        ObjectNode artifacts = mapper.createObjectNode();
        List<String> warnings = new ArrayList<>();
        List<NormalizedFinding> collected = new ArrayList<>();
        int successful = 0;

        for (String name : job.scanners) {
            Optional<Scanner> scanner = registry.get(name);
            if (scanner.isEmpty()) {
                String reason = ScanDiagnostics.describe(name, "unknown scanner");
                logService.append(job.id, "WARN: " + reason);
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
                continue;
            }
            logService.append(job.id, "Running scanner: " + name);
            try {
                ScanReport report = scanner.get().scan(target);
                byte[] rawBytes = report.rawReport().length == 0
                        ? "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)
                        : report.rawReport();
                JsonNode raw = mapper.readTree(rawBytes);
                artifacts.set(name, raw);
                collected.addAll(report.findings());
                warnings.addAll(report.warnings());
                successful++;
                logService.append(job.id, "Scanner " + name + " finished: "
                        + report.findings().size() + " finding(s)");
                for (String w : report.warnings()) {
                    logService.append(job.id, "WARN: " + w);
                }
            } catch (Exception exception) {
                String reason = ScanDiagnostics.describe(name, exception);
                logService.append(job.id, "ERROR: " + reason);
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
            }
        }

        try {
            findingService.persist(job.id, collected);
            byte[] raw = mapper.writeValueAsBytes(artifacts);
            boolean ok = successful > 0;
            if (ok) {
                updateImageDigest(job.imageId, artifacts);
            }
            logService.append(job.id, ok
                    ? "Scan completed (" + collected.size() + " total findings)"
                    : "Scan failed (no scanner succeeded)");
            jobService.finish(job.id, raw, ok, warnings);
        } catch (Exception exception) {
            String reason = ScanDiagnostics.describe("unable to persist results", exception);
            logService.append(job.id, "ERROR: " + reason);
            jobService.finish(job.id, new byte[0], false, List.of(reason));
        }
    }

    private void updateImageDigest(Long imageId, ObjectNode artifacts) {
        String digest = extractDigest(artifacts);
        if (digest == null || digest.isBlank()) {
            return;
        }
        QuarkusTransaction.requiringNew().run(() -> {
            Image entity = Image.findById(imageId);
            if (entity != null && !digest.equals(entity.digest)) {
                entity.digest = digest;
            }
        });
    }

    private static String extractDigest(ObjectNode artifacts) {
        JsonNode trivy = artifacts.path("trivy").path("Metadata").path("RepoDigests");
        if (trivy.isArray() && !trivy.isEmpty()) {
            String first = trivy.get(0).asText("");
            int at = first.indexOf('@');
            if (at >= 0) {
                return first.substring(at + 1);
            }
        }
        JsonNode grypeTarget = artifacts.path("grype").path("source").path("target");
        String manifestDigest = grypeTarget.path("manifestDigest").asText("");
        if (!manifestDigest.isBlank()) {
            return manifestDigest;
        }
        JsonNode grypeDigests = grypeTarget.path("repoDigests");
        if (grypeDigests.isArray() && !grypeDigests.isEmpty()) {
            String first = grypeDigests.get(0).asText("");
            int at = first.indexOf('@');
            if (at >= 0) {
                return first.substring(at + 1);
            }
        }
        return null;
    }

    private Map<String, String> resolveRegistryEnvironment(String reference) {
        String registryHost = extractRegistryHost(reference);
        if (registryHost == null) {
            return Map.of();
        }
        List<ContainerRegistry> registries = QuarkusTransaction.requiringNew().call(() -> ContainerRegistry.listAll());
        for (ContainerRegistry registry : registries) {
            if (registry.credentialsEncrypted == null) {
                continue;
            }
            String repoHost = extractHostFromUrl(registry.url);
            if (!registryHost.equalsIgnoreCase(repoHost)) {
                continue;
            }
            String raw = new String(cipher.decrypt(registry.credentialsEncrypted), StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                continue;
            }
            String username;
            String password;
            int colon = raw.indexOf(':');
            if (colon > 0) {
                username = raw.substring(0, colon);
                password = raw.substring(colon + 1);
            } else {
                username = "oauth2";
                password = raw;
            }
            Map<String, String> env = new HashMap<>();
            env.put("TRIVY_USERNAME", username);
            env.put("TRIVY_PASSWORD", password);
            env.put("GRYPE_REGISTRY_AUTH_AUTHORITY", registryHost);
            env.put("GRYPE_REGISTRY_AUTH_USERNAME", username);
            env.put("GRYPE_REGISTRY_AUTH_PASSWORD", password);
            return env;
        }
        return Map.of();
    }

    private static String normalizeImageReference(String reference) {
        if (reference == null || reference.isBlank()) {
            return reference;
        }
        int at = reference.indexOf('@');
        int colon = reference.indexOf(':');
        // A colon before the first slash is a port (e.g. localhost:5000/repo), not a tag separator.
        int firstSlash = reference.indexOf('/');
        int tagColon = (colon > firstSlash) ? colon : -1;
        int split = (at >= 0 && tagColon >= 0)
                ? Math.min(at, tagColon)
                : Math.max(at, tagColon);
        if (split < 0) {
            return reference.toLowerCase(Locale.ROOT);
        }
        return reference.substring(0, split).toLowerCase(Locale.ROOT) + reference.substring(split);
    }

    private static String extractRegistryHost(String reference) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        int slash = reference.indexOf('/');
        if (slash <= 0) {
            return null;
        }
        String firstSegment = reference.substring(0, slash);
        if (firstSegment.contains(".") || firstSegment.contains(":") || "localhost".equals(firstSegment)) {
            return firstSegment.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private static String extractHostFromUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String normalized = url.contains("://") ? url : "https://" + url;
            String host = URI.create(normalized).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
