package io.tidecheck.feature.codeanalysis.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * Scripted {@link ScannerProcess} for the Git unit tests: replays canned results in order and
 * records every invocation so the arguments, environment, and working directory can be asserted.
 */
final class ScriptedScannerProcess implements ScannerProcess {

    private final Deque<ProcessResult> scripted = new ArrayDeque<>();
    private final List<Invocation> invocations = new ArrayList<>();

    ScriptedScannerProcess(ProcessResult... results) {
        scripted.addAll(List.of(results));
    }

    List<Invocation> invocations() {
        return invocations;
    }

    Invocation invocation(int index) {
        return invocations.get(index);
    }

    @Override
    public ProcessResult run(String executable, List<String> arguments) {
        throw new UnsupportedOperationException("Callers must pass the environment and timeout");
    }

    @Override
    public ProcessResult run(
            String executable,
            List<String> arguments,
            Map<String, String> environment,
            Path workingDirectory,
            Duration timeout) {
        invocations.add(new Invocation(
                executable, List.copyOf(arguments), Map.copyOf(environment), workingDirectory, timeout));
        if (scripted.isEmpty()) {
            throw new AssertionError("Unexpected extra process call: " + executable + " " + arguments);
        }
        return scripted.removeFirst();
    }

    record Invocation(
            String executable,
            List<String> arguments,
            Map<String, String> environment,
            Path workingDirectory,
            Duration timeout) {
    }
}
