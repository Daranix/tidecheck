package io.tidecheck.feature.scheduling.adapters.out;

import io.tidecheck.feature.scheduling.application.ScheduleJobRegistry;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/**
 * Periodic safety net. It re-aligns the shared Quartz store with the {@code schedules}
 * table (catching rows removed out of band, for example by an image cascade delete) and
 * fails scans abandoned by a node that stopped checking in while this one kept running.
 */
@Dependent
@Unremovable
@DisallowConcurrentExecution
@RegisterForReflection
public class ScheduleReconcileJob implements Job {

    private final ScheduleJobRegistry registry;
    private final ScanJobService jobService;

    @Inject
    public ScheduleReconcileJob(ScheduleJobRegistry registry, ScanJobService jobService) {
        this.registry = registry;
        this.jobService = jobService;
    }

    @Override
    public void execute(JobExecutionContext context) {
        registry.reconcile();
        jobService.recoverAbandoned();
    }
}
