package io.tidecheck.feature.scanning.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.ScanJob;
import org.junit.jupiter.api.Test;

class ScanOutcomeTest {

    @Test
    void mixedOutcomeIsCompletedAndPartial() {
        ScanOutcome outcome = new ScanOutcome(1, 1);

        assertEquals(ScanJob.Status.COMPLETED, outcome.status());
        assertTrue(outcome.partial());
    }

    @Test
    void allSucceededIsCompletedAndNotPartial() {
        ScanOutcome outcome = new ScanOutcome(2, 0);

        assertEquals(ScanJob.Status.COMPLETED, outcome.status());
        assertFalse(outcome.partial());
    }

    @Test
    void allFailedIsFailedAndNotPartial() {
        ScanOutcome outcome = new ScanOutcome(0, 2);

        assertEquals(ScanJob.Status.FAILED, outcome.status());
        assertFalse(outcome.partial());
    }

    @Test
    void noScannerResultIsFailedAndNotPartial() {
        ScanOutcome outcome = new ScanOutcome(0, 0);

        assertEquals(ScanJob.Status.FAILED, outcome.status());
        assertFalse(outcome.partial());
    }
}
