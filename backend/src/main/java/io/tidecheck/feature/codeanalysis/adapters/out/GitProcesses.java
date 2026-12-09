package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Shared helpers for the Git processes this application spawns (clone, rev-parse, ls-remote).
 * They only depend on the URL and an optional credential, so both the checkout and the remote
 * inspection reuse the same credential handling instead of duplicating it.
 */
final class GitProcesses {

    /** Keeps the stored job message informative but bounded once the stage prefix is added. */
    private static final int MAX_DIAGNOSTIC_DETAIL = 400;

    private GitProcesses() {
    }

    /**
     * Builds the environment additions that authenticate an HTTP(S) remote. SSH remotes and
     * anonymous access need no additions, and the inherited environment is never replaced.
     */
    static Map<String, String> environment(String url, String credential) {
        Map<String, String> environment = new HashMap<>();
        // Windows rejects paths over MAX_PATH unless git is told to use the long-path API.
        environment.put("GIT_CONFIG_COUNT", "1");
        environment.put("GIT_CONFIG_KEY_0", "core.longpaths");
        environment.put("GIT_CONFIG_VALUE_0", "true");

        String scheme;
        try {
            scheme = URI.create(url).getScheme();
        } catch (IllegalArgumentException exception) {
            return Map.copyOf(environment);
        }
        if (credential == null || credential.isBlank()
                || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            return Map.copyOf(environment);
        }
        String username = "x-access-token";
        String password = credential;
        int separator = credential.indexOf(':');
        if (separator > 0) {
            username = credential.substring(0, separator);
            password = credential.substring(separator + 1);
        }
        String basic = Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
        environment.put("GIT_CONFIG_COUNT", "2");
        environment.put("GIT_CONFIG_KEY_1", "http." + url + ".extraHeader");
        environment.put("GIT_CONFIG_VALUE_1", "Authorization: Basic " + basic);
        return Map.copyOf(environment);
    }

    /**
     * Forbids git from asking for credentials on stdin. The interactive flows (connectivity
     * check, remote branch discovery) must fail fast instead of waiting on a prompt nobody
     * can answer, especially when the process inherits a terminal.
     */
    static Map<String, String> nonInteractive(Map<String, String> environment) {
        Map<String, String> merged = new HashMap<>(environment);
        merged.put("GIT_TERMINAL_PROMPT", "0");
        return Map.copyOf(merged);
    }

    /**
     * Builds the failure diagnostic from git's own output. Git reports the real cause on stderr
     * (missing branch, unreachable host, rejected authentication), so it must reach the caller
     * instead of being dropped.
     */
    static String describeFailure(String command, ProcessResult result) {
        String detail = result.stderrUtf8().strip();
        if (detail.isEmpty()) {
            detail = result.stdoutUtf8().strip();
        }
        if (detail.isEmpty()) {
            return command + " exited with code " + result.exitCode();
        }
        if (detail.length() > MAX_DIAGNOSTIC_DETAIL) {
            detail = detail.substring(0, MAX_DIAGNOSTIC_DETAIL).strip() + "...";
        }
        return command + " exited with code " + result.exitCode() + ": " + detail;
    }
}
