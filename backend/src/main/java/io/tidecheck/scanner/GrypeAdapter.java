package io.tidecheck.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Singleton
public class GrypeAdapter extends AbstractJsonScanner {

    @Inject
    public GrypeAdapter(
            ScannerProcess process,
            ObjectMapper mapper,
            @ConfigProperty(name = "tidecheck.scanners.root") String scannersRoot,
            @ConfigProperty(name = "tidecheck.scanners.architecture") String architecture) {
        super(process, mapper, scannersRoot, architecture);
    }

    @Override
    public String name() {
        return "grype";
    }

    @Override
    protected List<String> arguments(ScanTarget target) {
        return List.of(target.location(), "-o", "json", "--exit-code", "0");
    }

    @Override
    protected List<NormalizedFinding> extract(JsonNode root, ScanTarget target) {
        List<NormalizedFinding> findings = new ArrayList<>();
        JsonNode matches = root.get("matches");
        if (matches == null || !matches.isArray()) {
            return findings;
        }
        for (JsonNode match : matches) {
            JsonNode vulnerability = match.get("vulnerability");
            JsonNode artifact = match.get("artifact");
            String vulnId = text(vulnerability, "id");
            if (vulnId == null) {
                continue;
            }
            findings.add(new NormalizedFinding(
                    name(),
                    vulnId,
                    Severity.from(text(vulnerability, "severity")),
                    java.util.Optional.ofNullable(text(artifact, "name")).orElse("unknown"),
                    text(artifact, "version"),
                    text(vulnerability, "description")));
        }
        return findings;
    }
}
