package io.tidecheck.feature.scheduling.adapters.out;

import io.tidecheck.feature.scanning.application.ScanExecutor;
import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/**
 * Drains the {@code QUEUED} scan-job queue. Runs cluster-wide once per interval, so two
 * nodes never claim the same batch at the same time.
 */
@Dependent
@Unremovable
@DisallowConcurrentExecution
@RegisterForReflection
public class ScanExecutionJob implements Job {

    private static final Logger LOG = Logger.getLogger(ScanExecutionJob.class);

    private final ScanExecutor executor;

    @Inject
    public ScanExecutionJob(ScanExecutor executor) {
        this.executor = executor;
    }

    @Override
    public void execute(JobExecutionContext context) {
        long startedAt = System.nanoTime();
        int processed = executor.processQueuedJobs();
        if (processed > 0) {
            LOG.infof("Scan dispatcher processed %d queued job(s) in %d ms",
                    processed, (System.nanoTime() - startedAt) / 1_000_000L);
        }
    }
}
