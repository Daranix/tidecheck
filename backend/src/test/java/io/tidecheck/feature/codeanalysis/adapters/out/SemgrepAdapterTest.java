package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.AnalyzerFinding;
import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.scanning.domain.Severity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SemgrepAdapterTest {

    @Test
    void appliesConfiguredTargetSizeAndProcessTimeout() {
        AtomicReference<List<String>> commandArguments = new AtomicReference<>();
        AtomicReference<Duration> processTimeout = new AtomicReference<>();
        ScannerProcess process = new ScannerProcess() {
            @Override
            public ProcessResult run(String executable, List<String> arguments) {
                commandArguments.set(arguments);
                return new ProcessResult(0, "{\"results\":[]}".getBytes(), new byte[0]);
            }

            @Override
            public ProcessResult run(
                    String executable,
                    List<String> arguments,
                    Map<String, String> environment,
                    Path workingDirectory,
                    Duration timeout) {
                commandArguments.set(arguments);
                processTimeout.set(timeout);
                return new ProcessResult(0, "{\"results\":[]}".getBytes(), new byte[0]);
            }
        };
        Duration configuredTimeout = Duration.ofMinutes(3);

        new SemgrepAdapter(process, configuredTimeout, 4096L).run(Path.of("checkout"));

        assertEquals(
                List.of("--json", "--no-git-ignore", "--max-target-bytes", "4096", "."),
                commandArguments.get());
        assertEquals(configuredTimeout, processTimeout.get());
    }

    @Test
    void normalizesSemgrepJsonAndIgnoresMalformedEntries() {
        String report = """
                {
                  "results": [
                    {
                      "check_id": "java.lang.security.audit",
                      "path": "src/main/java/App.java",
                      "start": {"line": 12},
                      "end": {"line": 14},
                      "extra": {
                        "severity": "ERROR",
                        "message": "Unsafe operation",
                        "lines": "  runUnsafe();"
                      }
                    },
                    {"check_id": "missing-fields"},
                    null
                  ]
                }
                """;

        List<AnalyzerFinding> findings =
                SemgrepAdapter.parse(report, Path.of("checkout"));

        assertEquals(1, findings.size());
        assertEquals(new AnalyzerFinding(
                "java.lang.security.audit",
                "HIGH",
                "src/main/java/App.java",
                12,
                14,
                "Unsafe operation",
                "  runUnsafe();",
                false), findings.get(0));
    }

    @Test
    void capsSemgrepTextFieldsAtDiagnosticLimit() {
        String longText = "x".repeat(700);
        String report = """
                {
                  "results": [{
                    "check_id": "rule",
                    "path": "src/App.java",
                    "start": {"line": 1},
                    "end": {"line": 1},
                    "extra": {
                      "severity": "WARNING",
                      "message": "%s",
                      "lines": "%s"
                    }
                  }]
                }
                """.formatted(longText, longText);

        AnalyzerFinding finding =
                SemgrepAdapter.parse(report, Path.of("checkout")).get(0);

        assertEquals(500, finding.message().length());
        assertEquals(700, finding.codeSnippet().length());
        assertFalse(finding.codeSnippet().endsWith("…"));
        assertFalse(finding.truncated());
        assertEquals("MEDIUM", finding.severity());
    }

    @Test
    void flagsAPathCutAtThePathLimit() {
        String longPath = "src/" + "a".repeat(2_100) + ".java";
        String report = """
                {
                  "results": [{
                    "check_id": "rule",
                    "path": "%s",
                    "start": {"line": 1},
                    "end": {"line": 1},
                    "extra": {
                      "severity": "WARNING",
                      "message": "Long path"
                    }
                  }]
                }
                """.formatted(longPath);

        AnalyzerFinding finding = SemgrepAdapter.parse(report, Path.of("checkout")).get(0);

        assertEquals(2_048, finding.filePath().length());
        assertTrue(finding.filePath().endsWith("…"));
        assertTrue(finding.truncated());
    }

    @Test
    void readsTheCodeSnippetFromTheCheckout(@TempDir Path checkout) throws IOException {
        Files.createDirectories(checkout.resolve("src"));
        Files.writeString(checkout.resolve("src/App.java"), "package app;\n\nclass App {\n}\n");
        String report = """
                {
                  "results": [{
                    "check_id": "rule",
                    "path": "src/App.java",
                    "start": {"line": 3},
                    "end": {"line": 3},
                    "extra": {
                      "severity": "WARNING",
                      "message": "Empty class",
                      "lines": "requires login"
                    }
                  }]
                }
                """;

        AnalyzerFinding AnalyzerFinding = SemgrepAdapter.parse(report, checkout).get(0);

        assertEquals("class App {", AnalyzerFinding.codeSnippet());
    }

    @Test
    void dropsTheLoginPlaceholderWhenTheSnippetCannotBeRead() {
        String report = """
                {
                  "results": [{
                    "check_id": "rule",
                    "path": "src/Missing.java",
                    "start": {"line": 1},
                    "end": {"line": 1},
                    "extra": {
                      "severity": "INFO",
                      "message": "Unreadable",
                      "lines": "requires login"
                    }
                  }]
                }
                """;

        AnalyzerFinding AnalyzerFinding =
                SemgrepAdapter.parse(report, Path.of("checkout")).get(0);

        assertNull(AnalyzerFinding.codeSnippet());
    }

    @Test
    void rejectsMalformedSemgrepJson() {
        assertThrows(
                IllegalArgumentException.class,
                () -> SemgrepAdapter.parse("{not-json", Path.of("checkout")));
    }
}
