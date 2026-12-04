package io.tidecheck.feature.scanning.application;

import io.tidecheck.feature.scanning.ports.out.Scanner;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Normalizes scan diagnostics before they are persisted on a job.
 *
 * <p>Scanner stderr can be arbitrarily large and may contain ANSI escape sequences. The raw report
 * keeps the untouched output; the job-level message is a compact, human-readable summary whose
 * causes are separated by {@code " | "}.
 */
final class ScanDiagnostics {

    static final String SEPARATOR = " | ";
    static final int MAX_CAUSE_LENGTH = 500;

    private static final String TRUNCATION_MARK = "…";
    private static final String UNKNOWN_REASON = "unknown error";
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private ScanDiagnostics() {
    }

    /** Strips ANSI escapes, collapses whitespace, and caps the cause at {@link #MAX_CAUSE_LENGTH}. */
    static String sanitize(String message) {
        if (message == null) {
            return "";
        }
        String cleaned = ANSI_ESCAPE.matcher(message).replaceAll(" ");
        cleaned = WHITESPACE.matcher(cleaned).replaceAll(" ").trim();
        if (cleaned.length() <= MAX_CAUSE_LENGTH) {
            return cleaned;
        }
        return cleaned.substring(0, MAX_CAUSE_LENGTH - TRUNCATION_MARK.length()) + TRUNCATION_MARK;
    }

    /** Builds a {@code scope: reason} cause, falling back to the exception simple name. */
    static String describe(String scope, Throwable cause) {
        String reason = cause == null || cause.getMessage() == null || cause.getMessage().isBlank()
                ? cause == null ? null : cause.getClass().getSimpleName()
                : cause.getMessage();
        return describe(scope, reason);
    }

    /** Builds a {@code scope: reason} cause. Blank scopes render the reason alone. */
    static String describe(String scope, String reason) {
        String detail = reason == null || reason.isBlank() ? UNKNOWN_REASON : reason;
        String combined = scope == null || scope.isBlank() ? detail : scope + ": " + detail;
        return sanitize(combined);
    }

    /** Joins already-built causes with {@link #SEPARATOR}; returns {@code null} when none remain. */
    static String join(Collection<String> causes) {
        if (causes == null || causes.isEmpty()) {
            return null;
        }
        List<String> cleaned = causes.stream()
                .filter(Objects::nonNull)
                .map(ScanDiagnostics::sanitize)
                .filter(value -> !value.isEmpty())
                .toList();
        return cleaned.isEmpty() ? null : String.join(SEPARATOR, cleaned);
    }
}
