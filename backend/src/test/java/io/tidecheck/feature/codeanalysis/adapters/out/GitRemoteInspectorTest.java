package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.RemoteRefs;
import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GitRemoteInspectorTest {

    private static final String LS_REMOTE_OUTPUT = """
            ref: refs/heads/develop\tHEAD
            8f3c2a1d0b\tHEAD
            8f3c2a1d0b\trefs/heads/develop
            4e5f6a7b8c\trefs/heads/feature/checkout-retries
            a1b2c3d4e5\trefs/heads/main
            """;

    @Test
    void reportsTheDefaultBranchAndEveryAdvertisedHead() {
        GitRemoteInspector inspector = new GitRemoteInspector(successful(LS_REMOTE_OUTPUT), Duration.ofSeconds(30));

        RemoteRefs refs =
                inspector.inspect("https://github.com/acme/service.git", null);

        assertEquals("develop", refs.defaultBranch());
        assertEquals(List.of("develop", "feature/checkout-retries", "main"), refs.branches());
    }

    @Test
    void toleratesServersWithoutASymbolicHead() {
        GitRemoteInspector inspector = new GitRemoteInspector(
                successful("a1b2c3d4e5\trefs/heads/master\n"), Duration.ofSeconds(30));

        RemoteRefs refs =
                inspector.inspect("https://github.com/acme/service.git", null);

        assertNull(refs.defaultBranch());
        assertEquals(List.of("master"), refs.branches());
    }

    @Test
    void keepsTheDefaultBranchEvenWhenTheHeadLineIsTheOnlyReference() {
        GitRemoteInspector inspector = new GitRemoteInspector(
                successful("ref: refs/heads/trunk\tHEAD\n"), Duration.ofSeconds(30));

        RemoteRefs refs =
                inspector.inspect("https://github.com/acme/service.git", null);

        assertEquals("trunk", refs.defaultBranch());
        assertEquals(List.of("trunk"), refs.branches());
    }

    @Test
    void surfacesGitsExplanationWhenTheRemoteCannotBeReached() {
        GitRemoteInspector inspector = new GitRemoteInspector(
                new ScriptedScannerProcess(new ProcessResult(
                        128,
                        new byte[0],
                        "fatal: repository 'https://github.com/acme/missing.git/' not found"
                                .getBytes(StandardCharsets.UTF_8))),
                Duration.ofSeconds(30));

        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> inspector.inspect("https://github.com/acme/missing.git", null));

        assertEquals(
                "git ls-remote exited with code 128: "
                        + "fatal: repository 'https://github.com/acme/missing.git/' not found",
                failure.getMessage());
    }

    @Test
    void neverLetsGitPromptForCredentials() {
        ScriptedScannerProcess process = successful(LS_REMOTE_OUTPUT);
        GitRemoteInspector inspector = new GitRemoteInspector(process, Duration.ofSeconds(30));

        inspector.inspect("https://github.com/acme/service.git", null);

        assertEquals("0", process.invocation(0).environment().get("GIT_TERMINAL_PROMPT"));
    }

    @Test
    void authorizesPrivateRemotesWithTheSameHeaderAsTheClone() {
        ScriptedScannerProcess process = successful(LS_REMOTE_OUTPUT);
        GitRemoteInspector inspector = new GitRemoteInspector(process, Duration.ofSeconds(30));

        inspector.inspect("https://github.com/acme/service.git", "acme:secret-token");

        Map<String, String> environment = process.invocation(0).environment();
        String expected = Base64.getEncoder()
                .encodeToString("acme:secret-token".getBytes(StandardCharsets.UTF_8));
        assertEquals(
                "https://github.com/acme/service.git",
                environment.get("GIT_CONFIG_KEY_1")
                        .replace("http.", "")
                        .replace(".extraHeader", ""));
        assertEquals("Authorization: Basic " + expected, environment.get("GIT_CONFIG_VALUE_1"));
    }

    @Test
    void asksTheRemoteForHeadsOnlyAndProtectsTheUrlWithTheEndOfOptionsMarker() {
        ScriptedScannerProcess process = successful(LS_REMOTE_OUTPUT);
        GitRemoteInspector inspector = new GitRemoteInspector(process, Duration.ofSeconds(30));

        inspector.inspect("https://github.com/acme/service.git", null);

        assertEquals(
                List.of("ls-remote", "--symref", "--heads", "--", "https://github.com/acme/service.git"),
                process.invocation(0).arguments());
        assertEquals("git", process.invocation(0).executable());
        assertEquals(Duration.ofSeconds(30), process.invocation(0).timeout());
    }

    private static ScriptedScannerProcess successful(String stdout) {
        return new ScriptedScannerProcess(
                new ProcessResult(0, stdout.getBytes(StandardCharsets.UTF_8), new byte[0]));
    }
}
