package io.tidecheck.codeanalysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.scanner.ScannerProcess;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GitSourceCheckoutTest {

    @Test
    void reportsGitStderrWhenTheCloneFails() {
        ScriptedProcess process = new ScriptedProcess(new ScannerProcess.ProcessResult(
                128,
                new byte[0],
                "fatal: Remote branch main not found in upstream origin".getBytes(StandardCharsets.UTF_8)));
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> checkout.checkout("https://github.com/acme/service.git", "main", null));

        assertTrue(failure.getMessage().contains("128"), failure.getMessage());
        assertTrue(
                failure.getMessage().contains("fatal: Remote branch main not found in upstream origin"),
                failure.getMessage());
    }

    @Test
    void fallsBackToTheExitCodeWhenGitSaysNothing() {
        ScriptedProcess process = new ScriptedProcess(
                new ScannerProcess.ProcessResult(128, new byte[0], new byte[0]));
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> checkout.checkout("https://github.com/acme/service.git", "main", null));

        assertEquals("git clone exited with code 128", failure.getMessage());
    }

    @Test
    void returnsTheCheckedOutCommitUsingTheConfiguredBranch() {
        ScriptedProcess process = new ScriptedProcess(
                new ScannerProcess.ProcessResult(0, new byte[0], new byte[0]),
                new ScannerProcess.ProcessResult(0, "abc123\n".getBytes(StandardCharsets.UTF_8), new byte[0]));
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        try (GitSourceCheckout.Checkout source =
                checkout.checkout("https://github.com/acme/service.git", "release/1.0", null)) {
            assertEquals("abc123", source.commit());
        }

        List<String> cloneArguments = process.invocations.get(0).arguments();
        assertEquals("clone", cloneArguments.get(0));
        assertEquals("release/1.0", cloneArguments.get(cloneArguments.indexOf("--branch") + 1));
        assertTrue(cloneArguments.contains("--depth=1"), cloneArguments.toString());
    }

    @Test
    void sendsNoGitConfigurationWithoutACredential() {
        ScriptedProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("https://github.com/acme/service.git", "main", null).close();

        assertTrue(process.invocations.get(0).environment().isEmpty(),
                process.invocations.get(0).environment().toString());
    }

    @Test
    void authorizesHttpCredentialsThroughGitConfiguration() {
        ScriptedProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("https://github.com/acme/service.git", "main", "acme:secret-token").close();

        Map<String, String> environment = process.invocations.get(0).environment();
        assertEquals("1", environment.get("GIT_CONFIG_COUNT"));
        assertEquals(
                "http.https://github.com/acme/service.git.extraHeader",
                environment.get("GIT_CONFIG_KEY_0"));
        String expected = Base64.getEncoder()
                .encodeToString("acme:secret-token".getBytes(StandardCharsets.UTF_8));
        assertEquals("Authorization: Basic " + expected, environment.get("GIT_CONFIG_VALUE_0"));
    }

    @Test
    void ignoresCredentialsForSshRemotes() {
        ScriptedProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("git@github.com:acme/service.git", "main", "acme:secret-token").close();

        assertTrue(process.invocations.get(0).environment().isEmpty(),
                process.invocations.get(0).environment().toString());
    }

    private static ScriptedProcess successfulProcess() {
        return new ScriptedProcess(
                new ScannerProcess.ProcessResult(0, new byte[0], new byte[0]),
                new ScannerProcess.ProcessResult(0, "abc123\n".getBytes(StandardCharsets.UTF_8), new byte[0]));
    }

    private record Invocation(
            String executable, List<String> arguments, Map<String, String> environment, Path workingDirectory) {
    }

    private static final class ScriptedProcess implements ScannerProcess {

        private final Deque<ProcessResult> scripted = new ArrayDeque<>();
        private final List<Invocation> invocations = new ArrayList<>();

        private ScriptedProcess(ProcessResult... results) {
            scripted.addAll(List.of(results));
        }

        @Override
        public ProcessResult run(String executable, List<String> arguments) {
            throw new UnsupportedOperationException("GitSourceCheckout must pass its environment and timeout");
        }

        @Override
        public ProcessResult run(
                String executable,
                List<String> arguments,
                Map<String, String> environment,
                Path workingDirectory,
                Duration timeout) {
            invocations.add(new Invocation(
                    executable,
                    List.copyOf(arguments),
                    Map.copyOf(environment),
                    workingDirectory));
            if (scripted.isEmpty()) {
                throw new AssertionError("Unexpected extra process call: " + executable + " " + arguments);
            }
            return scripted.removeFirst();
        }
    }
}
