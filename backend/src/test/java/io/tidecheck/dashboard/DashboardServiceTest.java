package io.tidecheck.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DashboardServiceTest {

    @Test
    void aggregatesSeverityCountsSafely() {
        List<Object[]> rows = List.of(
                new Object[] {Finding.Severity.CRITICAL, 3L},
                new Object[] {Finding.Severity.HIGH, 11},
                new Object[] {null, 99L});

        Map<Finding.Severity, Long> aggregated = DashboardService.aggregateSeverityCounts(rows);

        assertEquals(2, aggregated.size());
        assertEquals(3L, aggregated.get(Finding.Severity.CRITICAL));
        assertEquals(11L, aggregated.get(Finding.Severity.HIGH));
    }

    @Test
    void emptyRowsProduceEmptyMap() {
        assertTrue(DashboardService.aggregateSeverityCounts(List.of()).isEmpty());
    }
}
