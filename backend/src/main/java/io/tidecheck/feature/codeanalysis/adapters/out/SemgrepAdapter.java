package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.codeanalysis.ports.out.AnalyzerFinding;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.codeanalysis.ports.out.StaticAnalyzerPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@ApplicationScoped
public class SemgrepAdapter implements StaticAnalyzerPort {

    private static final int MAX_TEXT_LENGTH = 500;
    /** Paths are identifiers, not prose: keep the full repository-relative path up to a generous bound. */
    private static final int MAX_PATH_LENGTH = 2_048;
    /** Snippets are source context, so they get a much wider bound than diagnostics. */
    private static final int MAX_SNIPPET_LENGTH = 16_384;
    private static final ObjectMapper JSON = new ObjectMapper();
    // Semgrep OSS withholds source snippets and fingerprints from unauthenticated runs
    // and writes this placeholder instead of the matched lines.
    private static final String REDACTED_SNIPPET = "requires login";

    private final ScannerProcess process;
    private final Duration timeout;
    private final long maxFileBytes;

    @Inject
    public SemgrepAdapter(
            ScannerProcess process,
            @ConfigProperty(name = "tidecheck.code-analysis.timeout", defaultValue = "PT10M")
                    Duration timeout,
            @ConfigProperty(name = "tidecheck.code-analysis.max-file-bytes", defaultValue = "524288000")
                    long maxFileBytes) {
        this.process = process;
        this.timeout = timeout;
        this.maxFileBytes = maxFileBytes;
    }

    public List<AnalyzerFinding> run(Path directory) {
        ProcessResult result = process.run(
                "semgrep",
                List.of(
                        "--json",
                        "--no-git-ignore",
                        "--max-target-bytes",
                        Long.toString(maxFileBytes),
                        "."),
                Map.of(),
                directory,
                timeout);
        List<AnalyzerFinding> findings = parse(result.stdoutUtf8(), directory);
        if (result.exitCode() != 0 && findings.isEmpty()) {
            throw new IllegalStateException("semgrep exited with code " + result.exitCode());
        }
        return findings;
    }

    public static List<AnalyzerFinding> parse(String json, Path sourceRoot) {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid Semgrep JSON report", exception);
        }
        JsonNode results = root == null ? null : root.get("results");
        if (results == null || !results.isArray()) {
            throw new IllegalArgumentException("Semgrep JSON report has no results array");
        }

        Path normalizedRoot = sourceRoot.toAbsolutePath().normalize();
        List<AnalyzerFinding> findings = new ArrayList<>();
        for (JsonNode result : results) {
            AnalyzerFinding finding = normalize(result, normalizedRoot);
            if (finding != null) {
                findings.add(finding);
            }
        }
        return List.copyOf(findings);
    }

    private static AnalyzerFinding normalize(JsonNode result, Path sourceRoot) {
        if (result == null || !result.isObject()) {
            return null;
        }
        String ruleId = text(result.get("check_id"));
        String rawPath = text(result.get("path"));
        JsonNode extra = result.get("extra");
        JsonNode start = result.get("start");
        JsonNode end = result.get("end");
        if (ruleId == null || rawPath == null || extra == null || !extra.isObject()
                || start == null || end == null) {
            return null;
        }
        int startLine = positiveLine(start.get("line"));
        int endLine = positiveLine(end.get("line"));
        String message = text(extra.get("message"));
        if (startLine == 0 || endLine == 0 || message == null) {
            return null;
        }
        String relative = relativePath(rawPath, sourceRoot);
        if (relative == null) {
            return null;
        }
        boolean pathTruncated = relative.length() > MAX_PATH_LENGTH;
        Snippet snippet = codeSnippet(
                extra, sourceRoot, relative, startLine, Math.max(startLine, endLine));
        boolean snippetTruncated = snippet != null
                && (snippet.truncated() || snippet.text().length() > MAX_SNIPPET_LENGTH);

        return new AnalyzerFinding(
                cap(ruleId, MAX_TEXT_LENGTH),
                normalizeSeverity(text(extra.get("severity"))),
                cap(relative, MAX_PATH_LENGTH),
                startLine,
                Math.max(startLine, endLine),
                cap(message, MAX_TEXT_LENGTH),
                snippet == null ? null : cap(snippet.text(), MAX_SNIPPET_LENGTH),
                pathTruncated || snippetTruncated);
    }

    /**
     * Reads the matched lines from the checkout instead of trusting Semgrep's {@code extra.lines}:
     * recent Semgrep releases replace that field with a login placeholder, so we cannot show the
     * AnalyzerFinding without a Semgrep account. The file is inside the checkout we just scanned, so reading
     * the range is reliable and keeps working offline.
     */
    private static Snippet codeSnippet(
            JsonNode extra, Path sourceRoot, String filePath, int startLine, int endLine) {
        Snippet fromSource = readLines(sourceRoot, filePath, startLine, endLine);
        if (fromSource != null) {
            return fromSource;
        }
        String reported = text(extra.get("lines"));
        if (reported == null || REDACTED_SNIPPET.equals(reported)) {
            return null;
        }
        return new Snippet(reported, reported.length() > MAX_SNIPPET_LENGTH);
    }

    private static Snippet readLines(Path sourceRoot, String filePath, int startLine, int endLine) {
        if (filePath == null || startLine <= 0) {
            return null;
        }
        Path path = sourceRoot.resolve(filePath).normalize();
        if (!path.startsWith(sourceRoot)) {
            return null;
        }
        StringBuilder snippet = new StringBuilder();
        boolean truncated = false;
        int lineNumber = 0;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while (lineNumber < endLine && (line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber < startLine) {
                    continue;
                }
                if (!snippet.isEmpty()) {
                    snippet.append('\n');
                }
                snippet.append(line);
                if (snippet.length() >= MAX_SNIPPET_LENGTH) {
                    truncated = true;
                    break;
                }
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        }
        return snippet.isEmpty() ? null : new Snippet(snippet.toString(), truncated);
    }

    private static int positiveLine(JsonNode value) {
        return value != null && value.canConvertToInt() && value.asInt() > 0
                ? value.asInt()
                : 0;
    }

    private static String text(JsonNode value) {
        return value != null && value.isTextual() && !value.asText().isBlank()
                ? value.asText()
                : null;
    }

    private static String relativePath(String rawPath, Path sourceRoot) {
        try {
            Path path = Path.of(rawPath);
            Path resolved = path.isAbsolute()
                    ? path.normalize()
                    : sourceRoot.resolve(path).normalize();
            if (!resolved.startsWith(sourceRoot)) {
                return null;
            }
            String relative = sourceRoot.relativize(resolved).toString().replace('\\', '/');
            return relative.isBlank() ? null : relative;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static String normalizeSeverity(String rawSeverity) {
        if (rawSeverity == null) {
            return "UNKNOWN";
        }
        return switch (rawSeverity.trim().toUpperCase(Locale.ROOT)) {
            case "ERROR", "HIGH" -> "HIGH";
            case "WARNING", "MEDIUM" -> "MEDIUM";
            case "CRITICAL" -> "CRITICAL";
            case "LOW" -> "LOW";
            case "INFO" -> "INFO";
            default -> "UNKNOWN";
        };
    }

    private static String cap(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
    }

    /** A snippet plus whether it was cut before the matched range ended. */
    private record Snippet(String text, boolean truncated) {
    }
}
