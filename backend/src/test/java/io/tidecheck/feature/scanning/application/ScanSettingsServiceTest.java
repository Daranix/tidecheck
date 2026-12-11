package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.ScanSettingsUpdate;
import io.tidecheck.feature.settings.domain.ScanSettingsView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ScanSettingsServiceTest {

    private SettingsService settings;
    private ScanJobService jobs;
    private ScanSettingsService service;

    @BeforeEach
    void setUp() {
        settings = mock(SettingsService.class);
        jobs = mock(ScanJobService.class);
        service = new ScanSettingsService(settings, jobs);
    }

    @Test
    void reportsTheEffectiveConcurrencyAndThePendingQueue() {
        when(settings.scanConcurrency()).thenReturn(4);
        when(jobs.countByStatus(ScanJob.Status.QUEUED)).thenReturn(7L);
        when(jobs.countByStatus(ScanJob.Status.RUNNING)).thenReturn(2L);

        ScanSettingsView view = service.read();

        assertEquals(4, view.maxConcurrentScans());
        assertEquals(7, view.pendingScans());
        assertEquals(2, view.runningScans());
    }

    @Test
    void updateDelegatesToSettingsAndReturnsTheFreshView() {
        when(settings.updateScanConcurrency(new ScanSettingsUpdate(3), "admin")).thenReturn(3);
        when(settings.scanConcurrency()).thenReturn(3);

        ScanSettingsView view = service.update(3, "admin");

        verify(settings).updateScanConcurrency(new ScanSettingsUpdate(3), "admin");
        assertEquals(3, view.maxConcurrentScans());
    }
}
