package io.tidecheck.feature.scanning.application;

import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.ScanSettingsUpdate;
import io.tidecheck.feature.settings.domain.ScanSettingsView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Objects;

/**
 * Composes the persisted scan concurrency setting with the live scan queue. The effective
 * value is re-read on every call, so the dispatcher sees a change on its next cycle.
 */
@ApplicationScoped
public class ScanSettingsService {

    private final SettingsService settings;
    private final ScanJobService jobs;

    @Inject
    public ScanSettingsService(SettingsService settings, ScanJobService jobs) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
    }

    public int effectiveConcurrency() {
        return settings.scanConcurrency();
    }

    public ScanSettingsView read() {
        return new ScanSettingsView(
                effectiveConcurrency(),
                (int) jobs.countByStatus(ScanJob.Status.QUEUED),
                (int) jobs.countByStatus(ScanJob.Status.RUNNING));
    }

    public ScanSettingsView update(Integer maxConcurrentScans, String actor) {
        settings.updateScanConcurrency(new ScanSettingsUpdate(maxConcurrentScans), actor);
        return read();
    }
}
