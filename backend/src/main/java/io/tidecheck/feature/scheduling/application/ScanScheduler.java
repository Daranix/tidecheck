package io.tidecheck.feature.scheduling.application;

import io.tidecheck.feature.scanning.application.ScanJobService;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import lombok.RequiredArgsConstructor;
import org.jboss.logging.Logger;

/**
 * Scheduler bootstrap. Quartz itself is started by the extension before regular
 * {@link StartupEvent} observers run, so the shared store is available here.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScanScheduler {

    private static final Logger LOG = Logger.getLogger(ScanScheduler.class);

    private final ScheduleJobRegistry registry;
    private final ScanJobService jobService;

    public void onStart(@Observes StartupEvent event) {
        // Jobs left RUNNING by a previous process can never finish. Only this node's
        // own jobs (and jobs of dead peers) are recovered, never a live peer's work.
        jobService.recoverStale();
        registry.reconcile();
        registry.registerInternalJobs();
        LOG.info("Quartz scheduler ready");
    }
}
