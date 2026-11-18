package io.tidecheck.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

abstract class AbstractJsonScanner implements Scanner {

    private final ScannerProcess process;
    private final String scannersRoot;
    private final String architecture;
    protected final ObjectMapper mapper;

    @Inject
    protected AbstractJsonScanner(
            ScannerProcess process,
            ObjectMapper mapper,
            @ConfigProperty(name = "tidecheck.scanners.root") String scannersRoot,
            @ConfigProperty(name = "tidecheck.scanners.architecture") String architecture) {
        this.process = process;
        this.mapper = mapper;
        this.scannersRoot = scannersRoot;
        this.architecture = architecture;
    }

    @Override
    public final ScanReport scan(ScanTarget target) {
        String executable = Path.of(scannersRoot, architecture, name()).toString();
        ScannerProcess.ProcessResult result = process.run(executable, arguments(target));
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
        if (result.exitCode() != 0 && (root == null || (!root.isObject() && !root.isArray()))) {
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

    private static String formatFailureMessage(String scanner, int exitCode, String stderr) {
        return stderr == null || stderr.isBlank()
                ? scanner + " failed with exit code " + exitCode
                : scanner + " failed with exit code " + exitCode + ": " + stderr;
    }
}
