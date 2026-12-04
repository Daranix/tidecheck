package io.tidecheck.feature.codeanalysis.ports.out;

import io.tidecheck.feature.scanning.domain.Severity;
import java.nio.file.Path;
import java.util.List;

/** Outbound port for the static analyser that produces findings for a checked-out tree. */
public interface StaticAnalyzerPort {

    List<Finding> run(Path directory);

    record Finding(
            String ruleId,
            String severity,
            String filePath,
            int startLine,
            int endLine,
            String message,
            String codeSnippet) {
    }
}
