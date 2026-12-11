package io.tidecheck.feature.mcp.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class McpArgsTest {

    @Test
    void blankInstantsBecomeNull() {
        assertNull(McpArgs.instant("createdAfter", null));
        assertNull(McpArgs.instant("createdAfter", "  "));
    }

    @Test
    void parsesIsoInstantsAndOffsetDateTimes() {
        assertEquals(
                Instant.parse("2026-11-18T10:00:00Z"),
                McpArgs.instant("createdAfter", "2026-11-18T10:00:00Z"));
        assertEquals(
                Instant.parse("2026-11-18T09:00:00Z"),
                McpArgs.instant("createdAfter", "2026-11-18T10:00:00+01:00"));
    }

    @Test
    void anInvalidInstantNamesTheArgument() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> McpArgs.instant("createdBefore", "yesterday"));

        assertTrue(error.getMessage().contains("createdBefore"));
    }

    @Test
    void severitiesMergeTheSingleValueAndTheCommaSeparatedListWithoutDuplicates() {
        Set<Finding.Severity> severities = McpArgs.severities(
                "HIGH", "critical, HIGH ,medium");

        assertEquals(
                Set.of(Finding.Severity.HIGH, Finding.Severity.CRITICAL, Finding.Severity.MEDIUM),
                severities);
    }

    @Test
    void anEmptySeveritySelectionMeansNoFilter() {
        assertTrue(McpArgs.severities(null, " ").isEmpty());
    }

    @Test
    void anUnknownSeverityIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> McpArgs.severities(null, "HIGH,SEVERE"));
    }
}
