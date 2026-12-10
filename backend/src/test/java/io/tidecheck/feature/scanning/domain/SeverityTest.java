package io.tidecheck.feature.scanning.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SeverityTest {

    @Test
    void mapsTheScannerVocabularyToBuckets() {
        assertEquals(Severity.CRITICAL, Severity.from("FATAL"));
        assertEquals(Severity.CRITICAL, Severity.from("critical"));
        assertEquals(Severity.HIGH, Severity.from("High"));
        assertEquals(Severity.MEDIUM, Severity.from("WARN"));
        assertEquals(Severity.MEDIUM, Severity.from("Moderate"));
        assertEquals(Severity.LOW, Severity.from("Minor"));
        assertEquals(Severity.LOW, Severity.from("Negligible"));
        assertEquals(Severity.INFO, Severity.from("Informational"));
    }

    @Test
    void keepsTrulyUnknownValuesAsUnknown() {
        assertEquals(Severity.UNKNOWN, Severity.from(null));
        assertEquals(Severity.UNKNOWN, Severity.from("  "));
        assertEquals(Severity.UNKNOWN, Severity.from("Unknown"));
        assertEquals(Severity.UNKNOWN, Severity.from("banana"));
    }
}
