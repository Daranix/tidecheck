package io.tidecheck.scanner;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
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
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command);
        if (environment != null && !environment.isEmpty()) {
            builder.environment().putAll(environment);
        }
        builder.redirectErrorStream(false);
        try (ExecutorService streamReaders = Executors.newVirtualThreadPerTaskExecutor()) {
            Process process = builder.start();
            // Drain stdout and stderr concurrently to avoid pipe deadlocks and keep waitFor bounded.
            CompletableFuture<byte[]> stdoutFuture =
                    CompletableFuture.supplyAsync(() -> readStream(process.getInputStream()), streamReaders);
            CompletableFuture<byte[]> stderrFuture =
                    CompletableFuture.supplyAsync(() -> readStream(process.getErrorStream()), streamReaders);

            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                stdoutFuture.cancel(true);
                stderrFuture.cancel(true);
                throw new IllegalStateException("Scanner timed out: " + executable);
            }

            byte[] stdout = unwrap(stdoutFuture, executable);
            byte[] stderr = unwrap(stderrFuture, executable);
            return new ProcessResult(process.exitValue(), stdout, stderr);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to run " + executable, exception);
        } catch (InterruptedException exception) {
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
