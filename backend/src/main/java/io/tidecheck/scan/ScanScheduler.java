package io.tidecheck.scan;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanScheduler {

    private final ScheduledScanTrigger trigger;
    private final ScanExecutor executor;
    private final ScanJobService jobService;

    /** Jobs left RUNNING by a previous process can never finish; fail them explicitly. */
    public void onStart(@Observes StartupEvent event) {
        jobService.recoverStale();
    }

    @Scheduled(every = "{tidecheck.scheduler.interval:30s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void tick() {
        trigger.triggerDue();
        executor.processQueuedJobs();
    }
}
