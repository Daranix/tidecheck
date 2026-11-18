package io.tidecheck.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Singleton;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Singleton
public class TrivyAdapter extends AbstractJsonScanner {

    @Inject
    public TrivyAdapter(
            ScannerProcess process,
            ObjectMapper mapper,
            @ConfigProperty(name = "tidecheck.scanners.root") String scannersRoot,
            @ConfigProperty(name = "tidecheck.scanners.architecture") String architecture) {
        super(process, mapper, scannersRoot, architecture);
    }

    @Override
    public String name() {
        return "trivy";
    }

    @Override
    protected List<String> arguments(ScanTarget target) {
        return List.of("image", "--format", "json", "--exit-code", "0", target.location());
    }

    @Override
    protected List<NormalizedFinding> extract(JsonNode root, ScanTarget target) {
        List<NormalizedFinding> findings = new ArrayList<>();
        JsonNode results = root.get("Results");
        if (results == null || !results.isArray()) {
            return findings;
        }
        for (JsonNode result : results) {
            String targetName = text(result, "Target");
            JsonNode vulnerabilities = result.get("Vulnerabilities");
            if (vulnerabilities == null || !vulnerabilities.isArray()) {
                continue;
            }
            for (JsonNode vulnerability : vulnerabilities) {
                String component = text(vulnerability, "PkgName");
                if (component == null) {
                    component = targetName;
                }
                String vulnId = text(vulnerability, "VulnerabilityID");
                if (vulnId == null) {
                    continue;
                }
                String detail = text(vulnerability, "Description");
                if (detail == null) {
                    detail = text(vulnerability, "Title");
                }
                findings.add(new NormalizedFinding(
                        name(),
                        vulnId,
                        Severity.from(text(vulnerability, "Severity")),
                        component,
                        text(vulnerability, "InstalledVersion"),
                        detail));
            }
        }
        return findings;
    }
}
