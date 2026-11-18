package io.tidecheck.scan;

import io.tidecheck.domain.Schedule;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;

@ApplicationScoped
public class ScheduledScanTrigger {

    private final ScanJobService jobService;

    @Inject
    public ScheduledScanTrigger(ScanJobService jobService) {
        this.jobService = jobService;
    }

    @Transactional
    public int triggerDue() {
        Instant now = Instant.now();
        List<Schedule> due = Schedule.find("enabled = true and nextRunAt <= ?1", now).list();
        for (Schedule schedule : due) {
            jobService.enqueue(
                    schedule.imageId,
                    List.of(schedule.scanners),
                    "schedule:" + schedule.id,
                    schedule.id);
            schedule.lastRunAt = now;
            schedule.nextRunAt = ScheduleService.nextRun(ScheduleService.validate(schedule.cron));
        }
        return due.size();
    }
}
