package io.tidecheck.feature.scheduling.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Date;
import java.util.TimeZone;
import org.junit.jupiter.api.Test;
import org.quartz.CronExpression;

class QuartzCronTest {

    @Test
    void addsSecondsAndRemapsDayOfWeekNumbers() {
        assertEquals("0 0 3 ? * 2,3,4,5,6", QuartzCron.toQuartz("0 3 * * 1-5"));
    }

    @Test
    void mapsBothSundayNumbersToQuartzOne() {
        assertEquals("0 0 0 ? * 1", QuartzCron.toQuartz("0 0 * * 0"));
        assertEquals("0 0 0 ? * 1", QuartzCron.toQuartz("0 0 * * 7"));
    }

    @Test
    void keepsWildcardDayOfWeekAsNoSpecificValue() {
        assertEquals("0 */15 * * * ?", QuartzCron.toQuartz("*/15 * * * *"));
    }

    @Test
    void keepsConstrainedDayOfMonthWhenDayOfWeekIsWildcard() {
        assertEquals("0 30 2 1 * ?", QuartzCron.toQuartz("30 2 1 * *"));
    }

    @Test
    void expandsStepDayOfWeekBeforeRemapping() {
        // UNIX */3 selects Sunday, Wednesday and Saturday -> Quartz 1, 4 and 7.
        assertEquals("0 0 0 ? * 1,4,7", QuartzCron.toQuartz("0 0 * * */3"));
    }

    @Test
    void convertedExpressionIsAcceptedByQuartzAndFiresOnWeekdays() throws Exception {
        String expression = QuartzCron.toQuartz("0 3 * * 1-5");
        CronExpression cron = new CronExpression(expression);
        cron.setTimeZone(TimeZone.getTimeZone("UTC"));

        Instant saturday = Instant.parse("2026-11-21T00:00:00Z");
        Date next = cron.getNextValidTimeAfter(Date.from(saturday));

        assertEquals(Instant.parse("2026-11-23T03:00:00Z"), next.toInstant());
    }

    @Test
    void rejectsMalformedExpressions() {
        assertThrows(IllegalArgumentException.class, () -> QuartzCron.toQuartz("not a cron"));
    }
}
