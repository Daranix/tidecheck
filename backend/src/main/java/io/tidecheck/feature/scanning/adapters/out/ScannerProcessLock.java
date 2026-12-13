package io.tidecheck.feature.scanning.adapters.out;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Serializes scanner processes that share an external cache or database. Trivy keeps a
 * single cache directory per user, so two concurrent invocations fail with
 * "Failed to acquire cache or database lock"; running them one at a time keeps the
 * shared cache warm without the contention. Different executables keep their own lock
 * so unrelated scanners still run in parallel.
 */
public final class ScannerProcessLock {

    private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public <T> T runSerially(String key, Supplier<T> action) {
        ReentrantLock lock = locks.computeIfAbsent(key == null ? "" : key, ignored -> new ReentrantLock());
        try {
            // Interruptible so a cancelled scan never starts its scanner once the lock frees.
            lock.lockInterruptibly();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while waiting for the scanner process lock: " + key, exception);
        }
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }
}
