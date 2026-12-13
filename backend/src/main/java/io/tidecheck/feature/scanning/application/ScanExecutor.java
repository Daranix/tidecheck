package io.tidecheck.feature.scanning.application;

import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.image.domain.ImageReference;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import io.tidecheck.feature.scanning.domain.ScanOutcome;
import io.tidecheck.feature.scanning.domain.ScanReport;
import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.tidecheck.feature.scanning.ports.out.ScannerResolver;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.annotation.PreDestroy;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class ScanExecutor {

    private static final Logger LOG = Logger.getLogger(ScanExecutor.class);

    private final ScannerResolver registry;
    private final ScanJobService jobService;
    private final FindingsWriter findingsWriter;
    private final ImageService imageService;
    private final ScanLogService logService;
    private final ObjectMapper mapper;
    private final CredentialCipher cipher;
    private final ScanSettingsService scanSettings;
    private final ScanRunRegistry runs;
    /** How often an owning worker checks whether another instance cancelled its job. */
    private final Duration cancelPollInterval;

    /**
     * Runs claimed scans off the Quartz thread. Instance-scoped on purpose: the bean owns the
     * executor so CDI destroys it exactly once, and a shutdown interrupts in-flight scans.
     */
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    /** Scans submitted but not yet finished; freed slots let the next cycle claim more work. */
    private final AtomicInteger inFlight = new AtomicInteger();

    @Inject
    public ScanExecutor(
            ScannerResolver registry,
            ScanJobService jobService,
            FindingsWriter findingsWriter,
            ImageService imageService,
            ScanLogService logService,
            ObjectMapper mapper,
            CredentialCipher cipher,
            ScanSettingsService scanSettings,
            ScanRunRegistry runs,
            @ConfigProperty(name = "tidecheck.scan.cancel-poll-interval", defaultValue = "PT2S")
            Duration cancelPollInterval) {
        this.registry = registry;
        this.jobService = jobService;
        this.findingsWriter = findingsWriter;
        this.imageService = imageService;
        this.logService = logService;
        this.mapper = mapper;
        this.cipher = cipher;
        this.scanSettings = scanSettings;
        this.runs = runs;
        this.cancelPollInterval = cancelPollInterval == null ? Duration.ofSeconds(2) : cancelPollInterval;
    }

    /** Stops accepting work and interrupts in-flight scans on application shutdown. */
    @PreDestroy
    void shutdown() {
        workers.shutdownNow();
    }

    /**
     * Claims queued jobs while a slot is free and runs them off the caller's thread. It never
     * waits for a running scan, so one hung job cannot starve the queue: the call returns as
     * soon as every slot is busy or the queue is empty, and the next cycle claims the freed
     * slots. Claiming stays atomic because {@link ScanJobService#claimQueued} marks the rows
     * RUNNING inside its own transaction.
     */
    public int processQueuedJobs() {
        int totalProcessed = 0;
        while (true) {
            // Re-read every cycle: a settings change applies without a restart.
            int maxConcurrentJobs = Math.max(1, scanSettings.effectiveConcurrency());
            int freeSlots = maxConcurrentJobs - inFlight.get();
            if (freeSlots <= 0) {
                return totalProcessed;
            }
            List<ScanJob> jobs = jobService.claimQueued(freeSlots);
            if (jobs.isEmpty()) {
                return totalProcessed;
            }
            for (ScanJob job : jobs) {
                inFlight.incrementAndGet();
                workers.execute(() -> {
                    try {
                        execute(job);
                    } finally {
                        inFlight.decrementAndGet();
                    }
                });
            }
            totalProcessed += jobs.size();
        }
    }

    private void execute(ScanJob job) {
        ScanRunRegistry.Registration registration = runs.register(job.id);
        Thread watcher = startCancellationWatcher(job.id, registration);
        try {
            runScan(job, registration);
        } finally {
            registration.close();
            watcher.interrupt();
        }
    }

    /**
     * Polls the persisted status while this instance owns the run. A re-launch on another
     * instance only writes {@code CANCELLED} to the shared database, so the owner must notice
     * it, interrupt its own worker and destroy its own scanner process.
     */
    private Thread startCancellationWatcher(UUID jobId, ScanRunRegistry.Registration registration) {
        return Thread.ofVirtual().name("scan-cancel-" + jobId).start(() -> {
            long pollMillis = Math.max(1L, cancelPollInterval.toMillis());
            while (!registration.isClosed()) {
                try {
                    Thread.sleep(pollMillis);
                } catch (InterruptedException interrupted) {
                    return;
                }
                if (registration.isClosed()) {
                    return;
                }
                ScanJob.Status status;
                try {
                    status = jobService.statusOf(jobId);
                } catch (RuntimeException failure) {
                    LOG.debugf(failure, "Unable to poll the status of scan job %s", jobId);
                    continue;
                }
                if (status == ScanJob.Status.CANCELLED) {
                    if (registration.cancel()) {
                        logService.append(jobId, "Scan cancelled: superseded by a newer scan for this image");
                        discardFindingsQuietly(jobId);
                    }
                    return;
                }
                if (status != null && status != ScanJob.Status.RUNNING) {
                    return; // finished by its own worker
                }
            }
        });
    }

    private void discardFindingsQuietly(UUID jobId) {
        try {
            jobService.discardFindings(jobId);
        } catch (RuntimeException failure) {
            LOG.warnf(failure, "Unable to discard the findings of cancelled scan job %s", jobId);
        }
    }

    private void runScan(ScanJob job, ScanRunRegistry.Registration registration) {
        if (registration.isCancelled()) {
            return;
        }
        Optional<Image> image = imageService.findEntity(job.imageId);
        if (image.isEmpty()) {
            logService.append(job.id, "ERROR: image not found (id=" + job.imageId + ")");
            jobService.finish(job.id, new byte[0], ScanOutcome.none(),
                    List.of(ScanDiagnostics.sanitize("image not found")));
            return;
        }

        logService.append(job.id, "Starting scan for " + image.get().reference
                + " (" + image.get().architecture + ") with scanners: " + String.join(", ", job.scanners));

        String normalizedReference = ImageReference.normalize(image.get().reference);
        ScanTarget target = new ScanTarget(
                normalizedReference,
                image.get().architecture,
                (Path) null,
                resolveRegistryEnvironment(normalizedReference));
        ObjectNode artifacts = mapper.createObjectNode();
        List<String> warnings = new ArrayList<>();
        List<NormalizedFinding> collected = new ArrayList<>();
        int successful = 0;
        int failed = 0;

        for (String name : job.scanners) {
            if (registration.isCancelled()) {
                return;
            }
            Optional<Scanner> scanner = registry.get(name);
            if (scanner.isEmpty()) {
                String reason = ScanDiagnostics.describe(name, "unknown scanner");
                logService.append(job.id, "WARN: " + reason);
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
                failed++;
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
                if (registration.isCancelled()) {
                    // The scanner was interrupted because the job was superseded.
                    return;
                }
                String reason = ScanDiagnostics.describe(name, exception);
                logService.append(job.id, "ERROR: " + ScanDiagnostics.describeFull(name, exception));
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
                failed++;
            }
        }

        if (registration.isCancelled()) {
            return;
        }
        ScanOutcome outcome = new ScanOutcome(successful, failed);
        try {
            findingsWriter.persist(job.id, collected);
            if (registration.isCancelled()) {
                // A cancel landed while findings were being written: never keep them.
                discardFindingsQuietly(job.id);
                return;
            }
            byte[] raw = mapper.writeValueAsBytes(artifacts);
            boolean ok = outcome.anySucceeded();
            boolean partial = outcome.partial();
            if (ok) {
                updateImageDigest(job.imageId, artifacts);
            }
            logService.append(job.id, !ok
                    ? "Scan failed (no scanner succeeded)"
                    : partial
                            ? "Scan completed partially (" + collected.size()
                                    + " total findings, some scanners failed)"
                            : "Scan completed (" + collected.size() + " total findings)");
            jobService.finish(job.id, raw, outcome, warnings);
        } catch (Exception exception) {
            if (registration.isCancelled()) {
                return;
            }
            String scope = "unable to persist " + collected.size() + " finding(s)";
            String reason = ScanDiagnostics.describe(scope, exception);
            jobService.finish(job.id, new byte[0], ScanOutcome.none(), List.of(reason));
            try {
                logService.append(job.id, "ERROR: " + ScanDiagnostics.describeFull(scope, exception));
            } catch (RuntimeException logFailure) {
                // Logging must never prevent the job from reaching a terminal state.
                LOG.warnf(logFailure, "Unable to append the failure log for scan job %s", job.id);
            }
        }
    }

    private void updateImageDigest(UUID imageId, ObjectNode artifacts) {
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
        String registryHost = ImageReference.parse(reference).host();
        if (registryHost == null) {
            return Map.of();
        }
        List<ContainerRegistry> registries = QuarkusTransaction.requiringNew().call(() -> ContainerRegistry.listAll());
        for (ContainerRegistry registry : registries) {
            if (registry.credentialsEncrypted == null) {
                continue;
            }
            String repoHost = ImageReference.hostFromUrl(registry.url);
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
}
