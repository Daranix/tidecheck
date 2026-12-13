package io.tidecheck.feature.scanning.application;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks the scan runs owned by this application instance so a supersede can cancel them.
 *
 * <p>State is deliberately instance-local: another node sharing the database only writes the
 * {@code CANCELLED} status, and the owner notices it through the status watcher in
 * {@link ScanExecutor}. Cancelling a run marks it and interrupts its worker exactly once,
 * which makes concurrent re-launches harmless: the loser's cancel is a no-op.
 */
@ApplicationScoped
public class ScanRunRegistry {

    private final ConcurrentHashMap<UUID, Registration> runs = new ConcurrentHashMap<>();

    /** Registers the calling thread as the owner of {@code jobId}. */
    public Registration register(UUID jobId) {
        Registration registration = new Registration(jobId, Thread.currentThread());
        Registration previous = runs.put(jobId, registration);
        if (previous != null) {
            previous.close();
        }
        return registration;
    }

    /** Marks the run cancelled and interrupts its worker; false when it is unknown or done. */
    public boolean cancel(UUID jobId) {
        Registration registration = runs.get(jobId);
        return registration != null && registration.cancel();
    }

    public boolean isCancelled(UUID jobId) {
        Registration registration = runs.get(jobId);
        return registration != null && registration.isCancelled();
    }

    /** Handle of one run: closed by the worker when it reaches a terminal state. */
    public final class Registration implements AutoCloseable {

        private final UUID jobId;
        private final Thread worker;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean closed = new AtomicBoolean();

        private Registration(UUID jobId, Thread worker) {
            this.jobId = jobId;
            this.worker = worker;
        }

        /** Marks the run cancelled and interrupts the worker once; idempotent. */
        public boolean cancel() {
            if (closed.get() || !cancelled.compareAndSet(false, true)) {
                return false;
            }
            worker.interrupt();
            return true;
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        public boolean isClosed() {
            return closed.get();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                runs.remove(jobId, this);
            }
        }
    }
}
