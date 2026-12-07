package io.tidecheck.feature.scheduling.application;

import java.util.UUID;
import io.tidecheck.feature.scheduling.ports.out.QuartzJobTypes;
import io.tidecheck.feature.scheduling.domain.ScheduleChanged;
import io.tidecheck.feature.scheduling.adapters.out.ScheduledScanJob;
import io.tidecheck.feature.scheduling.adapters.out.ScheduleReconcileJob;
import io.tidecheck.feature.scanning.domain.ScanQueued;
import io.tidecheck.feature.scheduling.adapters.out.ScanExecutionJob;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.domain.Schedule;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;

/**
 * Single point where the {@code schedules} table is projected into the Quartz store.
 *
 * <p>Every schedule owns one cron trigger. Because the store is the shared database,
 * a trigger is visible to every node and Quartz fires it on exactly one of them. The
 * registry is used at startup, after each CRUD change (post-commit) and by a periodic
 * reconciler that removes triggers whose schedule was deleted out of band.
 */
@ApplicationScoped
public class ScheduleJobRegistry {

    static final String SCHEDULE_GROUP = "tidecheck-schedules";
    private static final String SCHEDULE_JOB_PREFIX = "scan-schedule-";
    private static final String INTERNAL_GROUP = "tidecheck-internal";

    private static final JobKey EXECUTOR_JOB = new JobKey("scan-executor", INTERNAL_GROUP);
    private static final TriggerKey EXECUTOR_TRIGGER = new TriggerKey("scan-executor-trigger", INTERNAL_GROUP);
    private static final JobKey RECONCILE_JOB = new JobKey("schedule-reconciler", INTERNAL_GROUP);
    private static final TriggerKey RECONCILE_TRIGGER =
            new TriggerKey("schedule-reconciler-trigger", INTERNAL_GROUP);

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final long MIN_EXECUTOR_INTERVAL_MILLIS = 1_000L;
    private static final long MIN_RECONCILE_INTERVAL_MILLIS = 60_000L;
    private static final Logger LOG = Logger.getLogger(ScheduleJobRegistry.class);

    private final Scheduler scheduler;
    private final Duration executorInterval;
    private final Duration reconcileInterval;
    private final QuartzJobTypes jobTypes;

    @Inject
    public ScheduleJobRegistry(
            Scheduler scheduler,
            @ConfigProperty(name = "tidecheck.scheduler.interval", defaultValue = "30s")
            Duration executorInterval,
            @ConfigProperty(name = "tidecheck.scheduler.reconcile-interval", defaultValue = "5m")
            Duration reconcileInterval,
            QuartzJobTypes jobTypes) {
        this.scheduler = scheduler;
        this.executorInterval = executorInterval.isNegative() ? Duration.ofSeconds(30) : executorInterval;
        this.reconcileInterval = reconcileInterval.isNegative() ? Duration.ofMinutes(5) : reconcileInterval;
        this.jobTypes = jobTypes;
    }

    /** The subset of a schedule that Quartz needs; read inside a short transaction. */
    public record ScheduleSnapshot(UUID id, String name, String cron, boolean enabled) {

        static ScheduleSnapshot of(Schedule schedule) {
            return new ScheduleSnapshot(schedule.id, schedule.name, schedule.cron, schedule.enabled);
        }
    }

    static JobKey jobKey(UUID scheduleId) {
        return new JobKey(SCHEDULE_JOB_PREFIX + scheduleId, SCHEDULE_GROUP);
    }

    static TriggerKey triggerKey(UUID scheduleId) {
        return new TriggerKey(SCHEDULE_JOB_PREFIX + scheduleId, SCHEDULE_GROUP);
    }

    public static UUID scheduleId(JobKey key) {
        String name = key == null ? null : key.getName();
        if (name == null || !name.startsWith(SCHEDULE_JOB_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(name.substring(SCHEDULE_JOB_PREFIX.length()));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Aligns every persisted schedule with the Quartz store and drops orphans. */
    public void reconcile() {
        List<ScheduleSnapshot> snapshots = QuarkusTransaction.requiringNew().call(() ->
                Schedule.<Schedule>listAll().stream().map(ScheduleSnapshot::of).toList());
        Set<String> expected = new HashSet<>();
        for (ScheduleSnapshot snapshot : snapshots) {
            if (!snapshot.enabled()) {
                remove(snapshot.id());
                continue;
            }
            expected.add(jobKey(snapshot.id()).getName());
            upsert(snapshot);
        }
        try {
            for (JobKey key : scheduler.getJobKeys(GroupMatcher.jobGroupEquals(SCHEDULE_GROUP))) {
                if (!expected.contains(key.getName())) {
                    LOG.infof("Removing stale Quartz trigger %s (schedule no longer exists)", key.getName());
                    scheduler.deleteJob(key);
                }
            }
        } catch (SchedulerException exception) {
            throw new IllegalStateException("Unable to list scheduled scan triggers", exception);
        }
    }

    /** Registers the internal dispatcher and reconciler triggers exactly once per cluster. */
    public void registerInternalJobs() {
        long executorMillis = Math.max(MIN_EXECUTOR_INTERVAL_MILLIS, executorInterval.toMillis());
        ensureInternalJob(
                EXECUTOR_JOB,
                EXECUTOR_TRIGGER,
                jobTypes.scanExecution(),
                TriggerBuilder.newTrigger()
                        .withIdentity(EXECUTOR_TRIGGER)
                        .forJob(EXECUTOR_JOB)
                        .startAt(new Date(System.currentTimeMillis() + executorMillis))
                        .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                                .withIntervalInMilliseconds(executorMillis)
                                .repeatForever()
                                .withMisfireHandlingInstructionNextWithRemainingCount())
                        .build());

        long reconcileMillis = Math.max(MIN_RECONCILE_INTERVAL_MILLIS, reconcileInterval.toMillis());
        ensureInternalJob(
                RECONCILE_JOB,
                RECONCILE_TRIGGER,
                jobTypes.scheduleReconcile(),
                TriggerBuilder.newTrigger()
                        .withIdentity(RECONCILE_TRIGGER)
                        .forJob(RECONCILE_JOB)
                        .startAt(new Date(System.currentTimeMillis() + reconcileMillis))
                        .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                                .withIntervalInMilliseconds(reconcileMillis)
                                .repeatForever()
                                .withMisfireHandlingInstructionNextWithRemainingCount())
                        .build());
    }

    void onScanQueued(@Observes(during = TransactionPhase.AFTER_SUCCESS) ScanQueued event) {
        if (event == null || event.jobId() == null) {
            return;
        }
        try {
            if (scheduler.checkExists(EXECUTOR_JOB)) {
                scheduler.triggerJob(EXECUTOR_JOB);
            }
        } catch (SchedulerException exception) {
            LOG.debugf(exception, "Unable to trigger immediate scan execution for job %d", event.jobId());
        }
    }

    void onScheduleChanged(@Observes(during = TransactionPhase.AFTER_SUCCESS) ScheduleChanged event) {
        if (event.scheduleId() == null) {
            return;
        }
        if (event.removed()) {
            remove(event.scheduleId());
            return;
        }
        ScheduleSnapshot snapshot = QuarkusTransaction.requiringNew().call(() -> {
            Schedule schedule = Schedule.findById(event.scheduleId());
            return schedule == null ? null : ScheduleSnapshot.of(schedule);
        });
        if (snapshot == null || !snapshot.enabled()) {
            remove(event.scheduleId());
            return;
        }
        upsert(snapshot);
    }

    /** Creates or realigns the cron trigger of one schedule. */
    public void upsert(ScheduleSnapshot snapshot) {
        JobKey jobKey = jobKey(snapshot.id());
        TriggerKey triggerKey = triggerKey(snapshot.id());
        String expression = QuartzCron.toQuartz(snapshot.cron());
        try {
            if (scheduler.checkExists(triggerKey)) {
                Trigger existing = scheduler.getTrigger(triggerKey);
                if (existing instanceof CronTrigger cron && expression.equals(cron.getCronExpression())) {
                    return;
                }
                if (scheduler.rescheduleJob(triggerKey, cronTrigger(triggerKey, jobKey, expression)) != null) {
                    LOG.infof("Rescheduled Quartz trigger for schedule %d (%s)", snapshot.id(), snapshot.cron());
                    return;
                }
            }
            if (scheduler.checkExists(jobKey)) {
                scheduler.deleteJob(jobKey);
            }
            JobDetail detail = JobBuilder.newJob(jobTypes.scheduledScan())
                    .withIdentity(jobKey)
                    .withDescription("Tidecheck scan schedule " + snapshot.name())
                    .build();
            scheduler.scheduleJob(detail, cronTrigger(triggerKey, jobKey, expression));
            LOG.infof("Registered Quartz trigger for schedule %d (%s)", snapshot.id(), snapshot.cron());
        } catch (ObjectAlreadyExistsException conflict) {
            LOG.debugf("Quartz trigger for schedule %d already registered by another node", snapshot.id());
        } catch (SchedulerException exception) {
            throw new IllegalStateException(
                    "Unable to register the Quartz trigger for schedule " + snapshot.id(), exception);
        }
    }

    /** Removes the trigger of a deleted or disabled schedule. */
    public void remove(UUID scheduleId) {
        if (scheduleId == null) {
            return;
        }
        try {
            if (scheduler.deleteJob(jobKey(scheduleId))) {
                LOG.infof("Removed Quartz trigger for schedule %d", scheduleId);
            }
        } catch (SchedulerException exception) {
            throw new IllegalStateException(
                    "Unable to remove the Quartz trigger for schedule " + scheduleId, exception);
        }
    }

    private void ensureInternalJob(JobKey jobKey, TriggerKey triggerKey, Class<? extends Job> type, Trigger desired) {
        try {
            if (!scheduler.checkExists(jobKey)) {
                JobDetail detail = JobBuilder.newJob(type).withIdentity(jobKey).build();
                scheduler.scheduleJob(detail, desired);
                LOG.infof("Registered internal Quartz job %s", jobKey);
                return;
            }
            if (!scheduler.checkExists(triggerKey)) {
                scheduler.scheduleJob(desired);
                LOG.infof("Reattached missing trigger %s", triggerKey);
                return;
            }
            Trigger existing = scheduler.getTrigger(triggerKey);
            if (existing instanceof SimpleTrigger simple && desired instanceof SimpleTrigger wanted
                    && simple.getRepeatInterval() != wanted.getRepeatInterval()) {
                scheduler.rescheduleJob(triggerKey, desired);
                LOG.infof("Updated internal Quartz job %s interval to %d ms",
                        jobKey, wanted.getRepeatInterval());
            }
        } catch (ObjectAlreadyExistsException race) {
            LOG.debugf("Internal Quartz job %s already registered by another node", jobKey);
        } catch (SchedulerException exception) {
            throw new IllegalStateException("Unable to register the internal Quartz job " + jobKey, exception);
        }
    }

    private static CronTrigger cronTrigger(TriggerKey triggerKey, JobKey jobKey, String expression) {
        return TriggerBuilder.newTrigger()
                .withIdentity(triggerKey)
                .forJob(jobKey)
                .withSchedule(CronScheduleBuilder.cronSchedule(expression)
                        .inTimeZone(UTC)
                        .withMisfireHandlingInstructionDoNothing())
                .build();
    }
}
