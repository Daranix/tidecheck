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

@Singleton
public class DockleAdapter extends AbstractJsonScanner {

    @Inject
    public DockleAdapter(ScannerProcess process, ObjectMapper mapper) {
        super(process, mapper);
    }

    @Override
    public String name() {
        return "dockle";
    }

    @Override
    protected List<String> arguments(ScanTarget target) {
        return List.of("--format", "json", "--exit-code", "0", target.location());
    }

    @Override
    protected List<NormalizedFinding> extract(JsonNode root, ScanTarget target) {
        List<NormalizedFinding> findings = new ArrayList<>();
        JsonNode details = root.get("details");
        if (details == null || !details.isArray()) {
            return findings;
        }
        for (JsonNode detail : details) {
            String code = Optional.ofNullable(text(detail, "code")).orElse("DOCKLE-UNKNOWN");
            Severity severity = Severity.from(text(detail, "level"));
            JsonNode alerts = detail.get("alerts");
            if (alerts == null || !alerts.isArray() || alerts.isEmpty()) {
                findings.add(new NormalizedFinding(name(), code, severity, "image", null, null,
                        text(detail, "title")));
                continue;
            }
            for (JsonNode alert : alerts) {
                String message = alert.isTextual() ? alert.asText() : text(alert, "message");
                findings.add(new NormalizedFinding(
                        name(), code, severity, "image", null, null, message));
            }
        }
        return findings;
    }
}
