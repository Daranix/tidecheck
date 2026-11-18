package io.tidecheck.scan;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanScheduler {

    private final ScheduledScanTrigger trigger;
    private final ScanExecutor executor;

    @Scheduled(every = "{tidecheck.scheduler.interval:30s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void tick() {
        trigger.triggerDue();
        executor.processQueuedJobs();
    }
}
