package io.tidecheck.feature.reporting.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReportTypeTest {

    @Test
    void parsesWireValuesAndDefaultsToExecutive() {
        assertEquals(ReportType.EXECUTIVE, ReportType.fromWire(null));
        assertEquals(ReportType.EXECUTIVE, ReportType.fromWire("  "));
        assertEquals(ReportType.EXECUTIVE, ReportType.fromWire("executive"));
        assertEquals(ReportType.TECHNICAL, ReportType.fromWire("TECHNICAL"));
        assertEquals(ReportType.COMBINED, ReportType.fromWire("combined"));
        assertThrows(IllegalArgumentException.class, () -> ReportType.fromWire("summary"));
    }

    @Test
    void determinesWhichSectionsAreIncluded() {
        assertTrue(ReportType.EXECUTIVE.includesExecutive());
        assertFalse(ReportType.EXECUTIVE.includesTechnical());
        assertFalse(ReportType.TECHNICAL.includesExecutive());
        assertTrue(ReportType.TECHNICAL.includesTechnical());
        assertTrue(ReportType.COMBINED.includesExecutive());
        assertTrue(ReportType.COMBINED.includesTechnical());
    }
}
