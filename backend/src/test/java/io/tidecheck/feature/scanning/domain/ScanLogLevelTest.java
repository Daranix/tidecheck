package io.tidecheck.feature.scanning.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScanLogLevelTest {

    @Test
    void parsesLevelsCaseInsensitivelyAndAcceptsTheWarningAlias() {
        assertEquals(ScanLogLevel.INFO, ScanLogLevel.parse("info"));
        assertEquals(ScanLogLevel.WARN, ScanLogLevel.parse("Warn"));
        assertEquals(ScanLogLevel.WARN, ScanLogLevel.parse("WARNING"));
        assertEquals(ScanLogLevel.ERROR, ScanLogLevel.parse(" error "));
    }

    @Test
    void blankMeansNoFilterAndUnknownValuesAreRejected() {
        assertNull(ScanLogLevel.parse(null));
        assertNull(ScanLogLevel.parse("  "));

        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> ScanLogLevel.parse("SEVERE"));
        assertTrue(error.getMessage().contains("level"), error.getMessage());
    }

    @Test
    void aMinimumLevelIncludesItselfAndEverythingMoreSevere() {
        assertTrue(ScanLogLevel.INFO.includes(ScanLogLevel.INFO));
        assertTrue(ScanLogLevel.INFO.includes(ScanLogLevel.ERROR));
        assertTrue(ScanLogLevel.WARN.includes(ScanLogLevel.ERROR));
        assertFalse(ScanLogLevel.WARN.includes(ScanLogLevel.INFO));
        assertFalse(ScanLogLevel.ERROR.includes(ScanLogLevel.WARN));
    }

    @Test
    void classifiesALineFromItsPrefixedLevel() {
        assertEquals(ScanLogLevel.ERROR,
                ScanLogLevel.ofLine("[2026-01-01T10:00:00Z] ERROR: trivy exploded"));
        assertEquals(ScanLogLevel.WARN,
                ScanLogLevel.ofLine("[2026-01-01T10:00:00Z] WARN: registry slow"));
        assertEquals(ScanLogLevel.INFO,
                ScanLogLevel.ofLine("[2026-01-01T10:00:00Z] Running scanner: trivy"));
        assertEquals(ScanLogLevel.ERROR, ScanLogLevel.ofLine("ERROR: no timestamp"));
        assertEquals(ScanLogLevel.INFO, ScanLogLevel.ofLine(""));
    }
}
