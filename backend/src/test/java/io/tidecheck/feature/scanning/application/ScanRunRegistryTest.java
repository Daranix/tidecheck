package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * S4: cancellation is cooperative and instance-local. The registry marks a run cancelled and
 * interrupts its owning worker exactly once; a finished run is released and can no longer be
 * cancelled.
 */
class ScanRunRegistryTest {

    private static final UUID JOB_ID = UUID.randomUUID();

    private final ScanRunRegistry registry = new ScanRunRegistry();

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void cancelInterruptsTheOwningWorkerOnlyOnce() {
        try (ScanRunRegistry.Registration registration = registry.register(JOB_ID)) {
            assertTrue(registry.cancel(JOB_ID));
            assertTrue(registration.isCancelled());
            assertTrue(Thread.currentThread().isInterrupted());

            Thread.interrupted();
            assertFalse(registry.cancel(JOB_ID), "a second cancel must not interrupt again");
            assertFalse(Thread.currentThread().isInterrupted());
        }
    }

    @Test
    void closingAFinishedRunReleasesIt() {
        ScanRunRegistry.Registration registration = registry.register(JOB_ID);

        registration.close();

        assertTrue(registration.isClosed());
        assertFalse(registry.isCancelled(JOB_ID));
        assertFalse(registry.cancel(JOB_ID));
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void cancellingOneJobNeverTouchesAnother() {
        UUID other = UUID.randomUUID();
        try (ScanRunRegistry.Registration first = registry.register(JOB_ID);
                ScanRunRegistry.Registration second = registry.register(other)) {
            assertTrue(registry.cancel(other));
            Thread.interrupted();

            assertFalse(first.isCancelled());
            assertTrue(second.isCancelled());
        }
    }

    @Test
    void cancellingAnUnknownJobIsANoOp() {
        assertFalse(registry.cancel(UUID.randomUUID()));
        assertFalse(Thread.currentThread().isInterrupted());
    }
}
