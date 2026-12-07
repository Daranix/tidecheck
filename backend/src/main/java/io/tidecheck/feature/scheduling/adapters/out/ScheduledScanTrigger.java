package io.tidecheck.feature.scheduling.adapters.out;

import java.util.UUID;
import io.tidecheck.feature.scheduling.application.ScheduleService;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.quarkus.panache.common.Sort;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.Schedule;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Business action performed when a Quartz cron trigger fires: enqueue the scan and
 * advance the schedule bookkeeping. Quartz owns the timing; this class owns the data.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScheduledScanTrigger {

    private final ScanJobService jobService;

    /**
     * @param scheduleId       schedule that fired
     * @param scheduledFireTime cron fire time, or {@code null} for "now"
     * @return {@code false} when the schedule no longer exists or is disabled, which
     *         means its Quartz trigger is stale and can be reconciled away
     */
    @Transactional
    public boolean fire(UUID scheduleId, Instant scheduledFireTime) {
        if (scheduleId == null) {
            return false;
        }
        Schedule schedule = Schedule.findById(scheduleId);
        if (schedule == null || !schedule.enabled) {
            return false;
        }
        Instant firedAt = scheduledFireTime == null ? Instant.now() : scheduledFireTime;
        List<String> scanners = List.of(schedule.scanners);
        String triggeredBy = "schedule:" + schedule.id;
        if (schedule.imageId == null) {
            List<Image> activeImages = Image.list("status", Sort.by("id"), Image.Status.ACTIVE);
            for (Image image : activeImages) {
                jobService.enqueue(image.id, scanners, triggeredBy, schedule.id);
            }
        } else {
            jobService.enqueue(schedule.imageId, scanners, triggeredBy, schedule.id);
        }
        schedule.lastRunAt = firedAt;
        schedule.nextRunAt = ScheduleService.nextRun(ScheduleService.validate(schedule.cron), firedAt);
        schedule.updatedAt = Instant.now();
        return true;
    }
}
