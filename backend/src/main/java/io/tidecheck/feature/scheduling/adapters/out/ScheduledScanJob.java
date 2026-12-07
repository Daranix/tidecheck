package io.tidecheck.feature.scheduling.adapters.out;

import java.util.UUID;
import io.tidecheck.feature.scheduling.application.ScheduleJobRegistry;
import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.Date;
import org.jboss.logging.Logger;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;

/**
 * Fires one database-backed scan schedule. The trigger lives in the shared Quartz
 * store, so in clustered mode exactly one node receives each fire.
 *
 * <p>Quartz instantiates job classes itself, so this is a dependent CDI bean that must
 * stay in the container even though only Quartz resolves it.
 */
@Dependent
@Unremovable
@DisallowConcurrentExecution
@RegisterForReflection
public class ScheduledScanJob implements Job {

    private static final Logger LOG = Logger.getLogger(ScheduledScanJob.class);

    private final ScheduledScanTrigger trigger;

    @Inject
    public ScheduledScanJob(ScheduledScanTrigger trigger) {
        this.trigger = trigger;
    }

    @Override
    public void execute(JobExecutionContext context) {
        JobKey key = context.getJobDetail().getKey();
        UUID scheduleId = ScheduleJobRegistry.scheduleId(key);
        if (scheduleId == null) {
            LOG.warnf("Ignoring Quartz job with an unexpected identity: %s", key);
            return;
        }
        Date scheduled = context.getScheduledFireTime();
        Instant firedAt = scheduled == null ? Instant.now() : scheduled.toInstant();
        try {
            boolean current = trigger.fire(scheduleId, firedAt);
            if (!current) {
                LOG.debugf("Schedule %d no longer exists or is disabled; its trigger will be reconciled",
                        scheduleId);
            }
        } catch (RuntimeException exception) {
            // Keep the trigger: a transient failure must retry on the next cron fire.
            LOG.errorf(exception, "Unable to enqueue the scheduled scan for schedule %d", scheduleId);
        }
    }
}
