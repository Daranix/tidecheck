package io.tidecheck.feature.scanning.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Syft produces an SBOM; each package is normalized as an INFO finding. */
@Singleton
public class SyftAdapter extends AbstractJsonScanner {

    @Inject
    public SyftAdapter(ScannerProcess process, ObjectMapper mapper) {
        super(process, mapper);
    }

    @Override
    public String name() {
        return "syft";
    }

    @Override
    protected List<String> arguments(ScanTarget target) {
        return List.of(target.location(), "-o", "json");
    }

    @Override
    protected List<NormalizedFinding> extract(JsonNode root, ScanTarget target) {
        List<NormalizedFinding> findings = new ArrayList<>();
        JsonNode artifacts = root.get("artifacts");
        if (artifacts == null || !artifacts.isArray()) {
            return findings;
        }
        for (JsonNode artifact : artifacts) {
            String name = text(artifact, "name");
            if (name == null) {
                continue;
            }
            String identifier = Optional.ofNullable(text(artifact, "purl")).orElse(name);
            findings.add(new NormalizedFinding(
                    name(),
                    identifier,
                    Severity.INFO,
                    name,
                    text(artifact, "version"),
                    null,
                    "SBOM package"));
        }
        return findings;
    }
}
