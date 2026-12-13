package io.tidecheck.feature.scanning.adapters.out;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ScannerProcessLockTest {

    @Test
    void sameKeyNeverRunsConcurrently() throws Exception {
        ScannerProcessLock lock = new ScannerProcessLock();
        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicBoolean secondEntered = new AtomicBoolean(false);

        Thread first = new Thread(() -> lock.runSerially("trivy", () -> {
            firstInside.countDown();
            await(releaseFirst);
            return null;
        }));
        first.start();
        assertTrue(firstInside.await(2, TimeUnit.SECONDS));

        Thread second = new Thread(() -> lock.runSerially("trivy", () -> {
            secondEntered.set(true);
            return null;
        }));
        second.start();
        Thread.sleep(150);
        assertFalse(secondEntered.get(), "second action entered while the first held the same key");

        releaseFirst.countDown();
        first.join(2_000);
        second.join(2_000);
        assertTrue(secondEntered.get());
    }

    @Test
    void differentKeysRunConcurrently() throws Exception {
        ScannerProcessLock lock = new ScannerProcessLock();
        CountDownLatch bothInside = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        Runnable trivy = () -> lock.runSerially("trivy", () -> {
            bothInside.countDown();
            await(release);
            return null;
        });
        Runnable grype = () -> lock.runSerially("grype", () -> {
            bothInside.countDown();
            await(release);
            return null;
        });
        Thread a = new Thread(trivy);
        Thread b = new Thread(grype);
        a.start();
        b.start();

        assertTrue(bothInside.await(2, TimeUnit.SECONDS), "independent keys should run concurrently");
        release.countDown();
        a.join(2_000);
        b.join(2_000);
    }

    @Test
    void interruptedWaiterNeverRunsTheAction() throws Exception {
        ScannerProcessLock lock = new ScannerProcessLock();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> lock.runSerially("trivy", () -> {
            held.countDown();
            await(release);
            return null;
        }));
        holder.start();
        assertTrue(held.await(2, TimeUnit.SECONDS));

        AtomicBoolean ran = new AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Thread waiter = new Thread(() -> {
            try {
                lock.runSerially("trivy", () -> {
                    ran.set(true);
                    return null;
                });
            } catch (RuntimeException exception) {
                failure.set(exception);
            }
        });
        waiter.start();
        Thread.sleep(100);
        waiter.interrupt();
        waiter.join(2_000);

        release.countDown();
        holder.join(2_000);

        assertFalse(ran.get(), "a cancelled waiter must not start its scanner after the lock frees");
        assertTrue(failure.get() instanceof IllegalStateException, String.valueOf(failure.get()));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
