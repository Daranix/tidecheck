package io.tidecheck.feature.scheduling.application;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class CronValidationTest {

    @Test
    void acceptsFiveFieldCron() {
        assertDoesNotThrow(() -> ScheduleService.validate("0 3 * * 1-5"));
    }

    @Test
    void rejectsMalformedCron() {
        assertThrows(IllegalArgumentException.class, () -> ScheduleService.validate("not a cron"));
    }

    @Test
    void computesFutureNextRun() {
        Instant next = ScheduleService.nextRun(ScheduleService.validate("*/15 * * * *"));
        assertTrue(next.isAfter(Instant.now()));
        assertNotNull(next);
    }
}
