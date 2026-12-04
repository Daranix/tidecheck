package io.tidecheck.feature.scheduling.adapters.out;

import io.tidecheck.feature.scheduling.ports.out.QuartzJobTypes;
import jakarta.enterprise.context.ApplicationScoped;
import org.quartz.Job;

/** Driven adapter: the only place that knows the Quartz job implementations. */
@ApplicationScoped
public class QuartzJobTypesAdapter implements QuartzJobTypes {

    @Override
    public Class<? extends Job> scanExecution() {
        return ScanExecutionJob.class;
    }

    @Override
    public Class<? extends Job> scheduleReconcile() {
        return ScheduleReconcileJob.class;
    }

    @Override
    public Class<? extends Job> scheduledScan() {
        return ScheduledScanJob.class;
    }
}
