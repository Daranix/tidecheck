package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GitSourceCheckoutTest {

    @Test
    void reportsGitStderrWhenTheCloneFails() {
        ScriptedScannerProcess process = new ScriptedScannerProcess(new ProcessResult(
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
        ScriptedScannerProcess process =
                new ScriptedScannerProcess(new ProcessResult(128, new byte[0], new byte[0]));
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> checkout.checkout("https://github.com/acme/service.git", "main", null));

        assertEquals("git clone exited with code 128", failure.getMessage());
    }

    @Test
    void returnsTheCheckedOutCommitUsingTheConfiguredBranch() {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        try (GitSourceCheckout.CheckedOutSource source =
                checkout.checkout("https://github.com/acme/service.git", "release/1.0", null)) {
            assertEquals("abc123", source.commit());
        }

        List<String> cloneArguments = process.invocation(0).arguments();
        assertEquals("clone", cloneArguments.get(0));
        assertEquals("release/1.0", cloneArguments.get(cloneArguments.indexOf("--branch") + 1));
        assertTrue(cloneArguments.contains("--depth=1"), cloneArguments.toString());
    }

    @Test
    void sendsOnlyTheLongPathsConfigurationWithoutACredential() {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("https://github.com/acme/service.git", "main", null).close();

        Map<String, String> environment = process.invocation(0).environment();
        assertEquals("1", environment.get("GIT_CONFIG_COUNT"));
        assertEquals("core.longpaths", environment.get("GIT_CONFIG_KEY_0"));
        assertEquals("true", environment.get("GIT_CONFIG_VALUE_0"));
    }

    @Test
    void authorizesHttpCredentialsThroughGitConfiguration() {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("https://github.com/acme/service.git", "main", "acme:secret-token").close();

        Map<String, String> environment = process.invocation(0).environment();
        assertEquals("2", environment.get("GIT_CONFIG_COUNT"));
        assertEquals("core.longpaths", environment.get("GIT_CONFIG_KEY_0"));
        assertEquals("true", environment.get("GIT_CONFIG_VALUE_0"));
        assertEquals(
                "http.https://github.com/acme/service.git.extraHeader",
                environment.get("GIT_CONFIG_KEY_1"));
        String expected = Base64.getEncoder()
                .encodeToString("acme:secret-token".getBytes(StandardCharsets.UTF_8));
        assertEquals("Authorization: Basic " + expected, environment.get("GIT_CONFIG_VALUE_1"));
    }

    @Test
    void ignoresCredentialsForSshRemotes() {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        checkout.checkout("git@github.com:acme/service.git", "main", "acme:secret-token").close();

        Map<String, String> environment = process.invocation(0).environment();
        assertEquals("1", environment.get("GIT_CONFIG_COUNT"));
        assertEquals("core.longpaths", environment.get("GIT_CONFIG_KEY_0"));
    }

    @Test
    void removesAReadOnlyCheckoutDirectory() throws IOException {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        Path directory;
        try (GitSourceCheckout.CheckedOutSource source =
                checkout.checkout("https://github.com/acme/service.git", "main", null)) {
            directory = source.directory();
            Path pack = Files.writeString(directory.resolve("pack.pack"), "objects");
            markReadOnly(pack);
            assertTrue(Files.exists(pack));
        }

        assertFalse(Files.exists(directory), "checkout directory should be removed: " + directory);
    }

    @Test
    void toleratesACheckoutDirectoryThatIsAlreadyGone() throws IOException {
        ScriptedScannerProcess process = successfulProcess();
        GitSourceCheckout checkout = new GitSourceCheckout(process, Duration.ofMinutes(1));

        GitSourceCheckout.CheckedOutSource source =
                checkout.checkout("https://github.com/acme/service.git", "main", null);
        Files.delete(source.directory());

        assertDoesNotThrow(source::close);
    }

    private static void markReadOnly(Path path) throws IOException {
        try {
            Files.setAttribute(path, "dos:readonly", true);
        } catch (UnsupportedOperationException exception) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("r--r--r--"));
        }
    }

    private static ScriptedScannerProcess successfulProcess() {
        return new ScriptedScannerProcess(
                new ProcessResult(0, new byte[0], new byte[0]),
                new ProcessResult(0, "abc123\n".getBytes(StandardCharsets.UTF_8), new byte[0]));
    }
}
