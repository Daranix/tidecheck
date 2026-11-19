package io.tidecheck.scan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.image.ImageService;
import io.tidecheck.scanner.NormalizedFinding;
import io.tidecheck.scanner.ScanReport;
import io.tidecheck.scanner.ScanTarget;
import io.tidecheck.scanner.Scanner;
import io.tidecheck.scanner.ScannerRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ScanExecutor {

    private final ScannerRegistry registry;
    private final ScanJobService jobService;
    private final FindingService findingService;
    private final ImageService imageService;
    private final ObjectMapper mapper;

    @Inject
    public ScanExecutor(
            ScannerRegistry registry,
            ScanJobService jobService,
            FindingService findingService,
            ImageService imageService,
            ObjectMapper mapper) {
        this.registry = registry;
        this.jobService = jobService;
        this.findingService = findingService;
        this.imageService = imageService;
        this.mapper = mapper;
    }

    public int processQueuedJobs() {
        List<ScanJob> jobs = jobService.claimQueued(5);
        for (ScanJob job : jobs) {
            execute(job);
        }
        return jobs.size();
    }

    private void execute(ScanJob job) {
        Optional<Image> image = imageService.findEntity(job.imageId);
        if (image.isEmpty()) {
            jobService.finish(job.id, new byte[0], false, List.of(ScanDiagnostics.sanitize("image not found")));
            return;
        }

        ScanTarget target = new ScanTarget(
                image.get().reference, image.get().architecture, (Path) null);
        ObjectNode artifacts = mapper.createObjectNode();
        List<String> warnings = new ArrayList<>();
        List<NormalizedFinding> collected = new ArrayList<>();
        int successful = 0;

        for (String name : job.scanners) {
            Optional<Scanner> scanner = registry.get(name);
            if (scanner.isEmpty()) {
                String reason = ScanDiagnostics.describe(name, "unknown scanner");
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
                continue;
            }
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
            } catch (Exception exception) {
                String reason = ScanDiagnostics.describe(name, exception);
                warnings.add(reason);
                artifacts.putObject(name).put("error", reason);
            }
        }

        try {
            findingService.persist(job.id, collected);
            byte[] raw = mapper.writeValueAsBytes(artifacts);
            jobService.finish(job.id, raw, successful > 0, warnings);
        } catch (Exception exception) {
            jobService.finish(job.id, new byte[0], false,
                    List.of(ScanDiagnostics.describe("unable to persist results", exception)));
        }
    }
}
