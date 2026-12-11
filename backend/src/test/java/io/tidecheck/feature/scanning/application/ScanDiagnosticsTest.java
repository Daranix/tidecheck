package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScanDiagnosticsTest {

    @Test
    void sanitizeStripsAnsiAndCollapsesWhitespace() {
        String message = "\u001B[31mtrivy\u001B[0m failed\n\twith   exit code 1";

        assertEquals("trivy failed with exit code 1", ScanDiagnostics.sanitize(message));
    }

    @Test
    void sanitizeCapsLongMessages() {
        String sanitized = ScanDiagnostics.sanitize("x".repeat(2_000));

        assertEquals(ScanDiagnostics.MAX_CAUSE_LENGTH, sanitized.length());
        assertTrue(sanitized.endsWith(ScanDiagnostics.TRUNCATION_MARK));
        assertTrue(sanitized.contains("truncated"));
    }

    @Test
    void fullKeepsTheWholeMessageForTheScanLog() {
        String full = ScanDiagnostics.full("  " + "x".repeat(2_000) + "  ");

        assertEquals(2_000, full.length());
        assertFalse(full.contains("truncated"));
    }

    @Test
    void describeFallsBackToExceptionSimpleName() {
        assertEquals("grype: IllegalStateException",
                ScanDiagnostics.describe("grype", new IllegalStateException()));
    }

    @Test
    void describeIncludesScopeAndReason() {
        assertEquals("trivy: boom", ScanDiagnostics.describe("trivy", "boom"));
        assertEquals("boom", ScanDiagnostics.describe(null, "boom"));
        assertEquals("trivy: unknown error", ScanDiagnostics.describe("trivy", " "));
    }

    @Test
    void joinSkipsBlankCausesAndUsesSeparator() {
        assertNull(ScanDiagnostics.join(List.of()));
        assertNull(ScanDiagnostics.join(List.of("  ", "")));

        String joined = ScanDiagnostics.join(Arrays.asList("trivy: boom", null, "grype: kaput"));

        assertEquals("trivy: boom" + ScanDiagnostics.SEPARATOR + "grype: kaput", joined);
        assertFalse(joined.contains("\u001B"));
    }
}
