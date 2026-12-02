package io.tidecheck.codeanalysis;

import io.tidecheck.scanner.ScannerProcess;
import io.tidecheck.scanner.ScannerProcess.ProcessResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads the branch layout of a remote Git repository without cloning it.
 *
 * <p>{@code git ls-remote --symref --heads} is a single round trip that reports both the symbolic
 * default branch (the {@code ref: ... HEAD} line) and every advertised head, so the UI can show the
 * real branches instead of assuming {@code main}.
 */
@ApplicationScoped
public class GitRemoteInspector {

    static final String HEADS_PREFIX = "refs/heads/";
    private static final String SYMREF_PREFIX = "ref: ";

    private final ScannerProcess process;
    private final Duration timeout;

    @Inject
    public GitRemoteInspector(
            ScannerProcess process,
            @ConfigProperty(name = "tidecheck.code-analysis.remote-timeout", defaultValue = "PT30S")
                    Duration timeout) {
        this.process = process;
        this.timeout = timeout;
    }

    /**
     * @throws IllegalStateException when git cannot reach the remote, with git's own explanation.
     */
    public RemoteRefs inspect(String url, String credential) {
        Map<String, String> environment =
                GitProcesses.nonInteractive(GitProcesses.environment(url, credential));
        ProcessResult result = process.run(
                "git",
                List.of("ls-remote", "--symref", "--heads", "--", url),
                environment,
                null,
                timeout);
        if (result.exitCode() != 0) {
            throw new IllegalStateException(GitProcesses.describeFailure("git ls-remote", result));
        }
        return parse(result.stdoutUtf8());
    }

    /**
     * Parses {@code git ls-remote --symref --heads} output. Unparseable lines are ignored: servers
     * that do not advertise a symbol are still usable, they only lack a default branch.
     */
    static RemoteRefs parse(String stdout) {
        String defaultBranch = null;
        Set<String> branches = new TreeSet<>();
        for (String rawLine : stdout.split("\n")) {
            String line = rawLine.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith(SYMREF_PREFIX)) {
                String target = line.substring(SYMREF_PREFIX.length());
                int tab = target.indexOf('\t');
                if (tab >= 0) {
                    target = target.substring(0, tab);
                }
                target = target.strip();
                if (target.startsWith(HEADS_PREFIX)) {
                    defaultBranch = target.substring(HEADS_PREFIX.length());
                }
                continue;
            }
            int tab = line.indexOf('\t');
            if (tab < 0) {
                continue;
            }
            String ref = line.substring(tab + 1).strip();
            if (ref.startsWith(HEADS_PREFIX)) {
                branches.add(ref.substring(HEADS_PREFIX.length()));
            }
        }
        if (defaultBranch != null) {
            branches.add(defaultBranch);
        }
        return new RemoteRefs(defaultBranch, List.copyOf(branches));
    }

    /** @param defaultBranch may be {@code null} when the server advertises no HEAD symbol. */
    public record RemoteRefs(String defaultBranch, List<String> branches) {
    }
}
