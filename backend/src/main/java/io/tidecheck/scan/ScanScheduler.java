package io.tidecheck.scan;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ScanScheduler {

    private final ScheduledScanTrigger trigger;
    private final ScanExecutor executor;

    @Inject
    public ScanScheduler(ScheduledScanTrigger trigger, ScanExecutor executor) {
        this.trigger = trigger;
        this.executor = executor;
    }

    @Scheduled(every = "{tidecheck.scheduler.interval:30s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void tick() {
        trigger.triggerDue();
        executor.processQueuedJobs();
    }
}
