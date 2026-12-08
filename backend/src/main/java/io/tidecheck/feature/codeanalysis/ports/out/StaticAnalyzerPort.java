package io.tidecheck.feature.codeanalysis.ports.out;

import io.tidecheck.feature.scanning.domain.Severity;
import java.nio.file.Path;
import java.util.List;

/** Outbound port for the static analyser that produces findings for a checked-out tree. */
public interface StaticAnalyzerPort {

    List<AnalyzerFinding> run(Path directory);

}
