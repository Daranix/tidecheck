package io.tidecheck.feature.scanning.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProcessScannerProcessTest {

    @Test
    void drainsLargeStdoutAndStderrWithoutDeadlock() throws Exception {
        ProcessScannerProcess runner = new ProcessScannerProcess(Duration.ofSeconds(10));
        ProcessResult result = runner.run(
                javaExecutable(),
                List.of("-cp", testClassesPath(), HelperProcess.class.getName(), "flood"));

        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().length >= 256 * 1024);
        assertTrue(result.stderr().length >= 256 * 1024);
    }

    @Test
    void enforcesTimeoutWhenChildHangs() throws Exception {
        ProcessScannerProcess runner = new ProcessScannerProcess(Duration.ofMillis(250));
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> runner.run(
                javaExecutable(),
                List.of("-cp", testClassesPath(), HelperProcess.class.getName(), "hang")));

        assertTrue(ex.getMessage().contains("timed out"));
    }

    @Test
    void enforcesPerInvocationTimeoutWithoutChangingDefault() throws Exception {
        ProcessScannerProcess runner = new ProcessScannerProcess(Duration.ofSeconds(10));
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> runner.run(
                javaExecutable(),
                List.of("-cp", testClassesPath(), HelperProcess.class.getName(), "hang"),
                java.util.Map.of(),
                null,
                Duration.ofMillis(250)));

        assertTrue(ex.getMessage().contains("timed out"));
    }

    @Test
    void anInterruptedCallerDoesNotStartTheProcess() throws Exception {
        ProcessScannerProcess runner = new ProcessScannerProcess(Duration.ofSeconds(10));
        Thread.currentThread().interrupt();
        try {
            IllegalStateException ex = assertThrows(IllegalStateException.class, () -> runner.run(
                    javaExecutable(),
                    List.of("-cp", testClassesPath(), HelperProcess.class.getName(), "hang")));
            assertTrue(ex.getMessage().contains("cancelled"), ex.getMessage());
        } finally {
            Thread.interrupted();
        }
    }

    private static String javaExecutable() {
        return ProcessHandle.current().info().command().orElse("java");
    }

    private static String testClassesPath() throws Exception {
        return Path.of(HelperProcess.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
    }

    public static final class HelperProcess {
        public static void main(String[] args) throws InterruptedException {
            if (args.length > 0 && "hang".equals(args[0])) {
                Thread.sleep(10_000);
                return;
            }
            byte[] block = "0123456789abcdef".repeat(64).getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 256; i++) {
                System.err.writeBytes(block);
                System.out.writeBytes(block);
            }
            System.err.flush();
            System.out.flush();
        }
    }
}
