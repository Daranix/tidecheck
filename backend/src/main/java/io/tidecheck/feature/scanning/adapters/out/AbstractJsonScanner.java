package io.tidecheck.feature.scanning.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.domain.ScanReport;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;

abstract class AbstractJsonScanner implements Scanner {

    private final ScannerProcess process;
    protected final ObjectMapper mapper;

    @Inject
    protected AbstractJsonScanner(ScannerProcess process, ObjectMapper mapper) {
        this.process = process;
        this.mapper = mapper;
    }

    @Override
    public final ScanReport scan(ScanTarget target) {
        ProcessResult result = process.run(name(), arguments(target), target.environment());
        List<String> warnings = new ArrayList<>();
        String stderr = result.stderrUtf8().trim();
        if (!stderr.isBlank()) {
            warnings.add(name() + ": " + stderr);
        }
        if (result.stdout() == null || result.stdout().length == 0) {
            if (result.exitCode() != 0) {
                throw new IllegalStateException(formatFailureMessage(name(), result.exitCode(), stderr));
            }
            return new ScanReport(name(), new byte[0], List.of(), warnings);
        }
        JsonNode root;
        try {
            root = mapper.readTree(result.stdout());
        } catch (Exception exception) {
            if (result.exitCode() != 0) {
                throw new IllegalStateException(
                        formatFailureMessage(name(), result.exitCode(), stderr), exception);
            }
            throw new IllegalStateException(name() + " returned malformed JSON", exception);
        }
        // Every shipped scanner exits 0 even when it reports findings (trivy and dockle
        // pass --exit-code 0, grype runs without --fail-on), so a non-zero exit is a real
        // failure even when partial JSON was written before the process died.
        if (result.exitCode() != 0) {
            throw new IllegalStateException(formatFailureMessage(name(), result.exitCode(), stderr));
        }
        List<NormalizedFinding> findings = extract(root, target);
        return new ScanReport(name(), result.stdout(), findings, warnings);
    }

    protected abstract List<String> arguments(ScanTarget target);

    protected abstract List<NormalizedFinding> extract(JsonNode root, ScanTarget target);

    protected static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    /** Trims a reported text and treats an empty result as absent, so it is never guessed. */
    protected static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String formatFailureMessage(String scanner, int exitCode, String stderr) {
        return stderr == null || stderr.isBlank()
                ? scanner + " failed with exit code " + exitCode
                : scanner + " failed with exit code " + exitCode + ": " + stderr;
    }
}
