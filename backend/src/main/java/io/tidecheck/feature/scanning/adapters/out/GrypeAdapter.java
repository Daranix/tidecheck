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
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Singleton
public class GrypeAdapter extends AbstractJsonScanner {

    @Inject
    public GrypeAdapter(ScannerProcess process, ObjectMapper mapper) {
        super(process, mapper);
    }

    @Override
    public String name() {
        return "grype";
    }

    @Override
    protected List<String> arguments(ScanTarget target) {
        String source = target.archivePath() != null
                ? target.archivePath().toString()
                : "registry:" + target.reference();
        return List.of(source, "-o", "json");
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
                    firstFixVersion(vulnerability),
                    text(vulnerability, "description")));
        }
        return findings;
    }

    /** Grype reports the candidate fix versions as a list; the first reported one is used. */
    private static String firstFixVersion(JsonNode vulnerability) {
        JsonNode fix = vulnerability == null ? null : vulnerability.get("fix");
        JsonNode versions = fix == null ? null : fix.get("versions");
        if (versions == null || !versions.isArray()) {
            return null;
        }
        for (JsonNode version : versions) {
            String candidate = version.isTextual() ? blankToNull(version.asText()) : null;
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }
}
