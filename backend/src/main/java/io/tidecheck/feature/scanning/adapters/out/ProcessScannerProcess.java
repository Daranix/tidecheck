package io.tidecheck.feature.scanning.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@ApplicationScoped
public class ProcessScannerProcess implements ScannerProcess {

    private final Duration timeout;
    private final ScannerProcessLock processLock = new ScannerProcessLock();

    public ProcessScannerProcess() {
        this(TIMEOUT);
    }

    ProcessScannerProcess(Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public ProcessResult run(String executable, List<String> arguments) {
        return run(executable, arguments, Map.of());
    }

    @Override
    public ProcessResult run(String executable, List<String> arguments, Map<String, String> environment) {
        return run(executable, arguments, environment, null);
    }

    @Override
    public ProcessResult run(
            String executable, List<String> arguments, Map<String, String> environment, Path workingDirectory) {
        return run(executable, arguments, environment, workingDirectory, timeout);
    }

    @Override
    public ProcessResult run(
            String executable,
            List<String> arguments,
            Map<String, String> environment,
            Path workingDirectory,
            Duration processTimeout) {
        if (Thread.currentThread().isInterrupted()) {
            // The owning scan was cancelled: never queue a scanner for a superseded job.
            throw new IllegalStateException("Scanner cancelled: " + executable);
        }
        // Scanners such as trivy share one cache directory; serialize them so concurrent
        // scans never collide on its lock while unrelated executables stay parallel.
        return processLock.runSerially(executable, () ->
                runUnlocked(executable, arguments, environment, workingDirectory, processTimeout));
    }

    private ProcessResult runUnlocked(
            String executable,
            List<String> arguments,
            Map<String, String> environment,
            Path workingDirectory,
            Duration processTimeout) {
        if (Thread.currentThread().isInterrupted()) {
            // The owning scan was cancelled: never start a scanner for a superseded job.
            throw new IllegalStateException("Scanner cancelled: " + executable);
        }
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            builder.directory(workingDirectory.toFile());
        }
        if (environment != null && !environment.isEmpty()) {
            builder.environment().putAll(environment);
        }
        builder.redirectErrorStream(false);
        Process process = null;
        try (ExecutorService streamReaders = Executors.newVirtualThreadPerTaskExecutor()) {
            Process started = builder.start();
            process = started;
            // Drain stdout and stderr concurrently to avoid pipe deadlocks and keep waitFor bounded.
            CompletableFuture<byte[]> stdoutFuture =
                    CompletableFuture.supplyAsync(() -> readStream(started.getInputStream()), streamReaders);
            CompletableFuture<byte[]> stderrFuture =
                    CompletableFuture.supplyAsync(() -> readStream(started.getErrorStream()), streamReaders);

            boolean finished = started.waitFor(processTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                started.destroyForcibly();
                started.waitFor(5, TimeUnit.SECONDS);
                stdoutFuture.cancel(true);
                stderrFuture.cancel(true);
                throw new IllegalStateException("Scanner timed out: " + executable);
            }

            byte[] stdout = unwrap(stdoutFuture, executable);
            byte[] stderr = unwrap(stderrFuture, executable);
            return new ProcessResult(started.exitValue(), stdout, stderr);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to run " + executable, exception);
        } catch (InterruptedException exception) {
            if (process != null) {
                process.destroyForcibly();
                try {
                    process.waitFor(5, TimeUnit.SECONDS);
                } catch (InterruptedException suppressed) {
                    exception.addSuppressed(suppressed);
                }
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running " + executable, exception);
        }
    }

    private static byte[] readStream(InputStream stream) {
        try (InputStream in = stream) {
            return in.readAllBytes();
        } catch (IOException exception) {
            throw new CompletionException(exception);
        }
    }

    private static byte[] unwrap(CompletableFuture<byte[]> future, String executable) {
        try {
            return future.join();
        } catch (CompletionException exception) {
            throw new IllegalStateException("Failed reading output from " + executable, exception.getCause());
        }
    }
}
