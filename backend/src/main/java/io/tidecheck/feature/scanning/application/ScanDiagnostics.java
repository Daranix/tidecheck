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
    /** Explicit marker appended when a message is capped, so truncation is never silent. */
    static final String TRUNCATION_MARK = " … [truncated]";

    private static final String UNKNOWN_REASON = "unknown error";
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private ScanDiagnostics() {
    }

    /** Strips ANSI escapes, collapses whitespace, and caps the cause at {@link #MAX_CAUSE_LENGTH}. */
    static String sanitize(String message) {
        return truncate(clean(message), MAX_CAUSE_LENGTH);
    }

    /** Cleans a cause without capping it, so the scan log can keep the full text. */
    static String full(String message) {
        return clean(message);
    }

    /** Caps a value at {@code max}, appending {@link #TRUNCATION_MARK} when it does not fit. */
    static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        if (value.length() <= max) {
            return value;
        }
        int keep = Math.max(0, max - TRUNCATION_MARK.length());
        return value.substring(0, keep) + TRUNCATION_MARK;
    }

    private static String clean(String message) {
        if (message == null) {
            return "";
        }
        String cleaned = ANSI_ESCAPE.matcher(message).replaceAll(" ");
        return WHITESPACE.matcher(cleaned).replaceAll(" ").trim();
    }

    /** Builds a {@code scope: reason} cause, falling back to the exception simple name. */
    static String describe(String scope, Throwable cause) {
        return sanitize(combine(scope, reasonOf(cause)));
    }

    /** Like {@link #describe(String, Throwable)} but keeps the whole cause for the scan log. */
    static String describeFull(String scope, Throwable cause) {
        return full(combine(scope, reasonOf(cause)));
    }

    /** Builds a {@code scope: reason} cause. Blank scopes render the reason alone. */
    static String describe(String scope, String reason) {
        return sanitize(combine(scope, reason));
    }

    private static String reasonOf(Throwable cause) {
        if (cause == null) {
            return null;
        }
        return cause.getMessage() == null || cause.getMessage().isBlank()
                ? cause.getClass().getSimpleName()
                : cause.getMessage();
    }

    private static String combine(String scope, String reason) {
        String detail = reason == null || reason.isBlank() ? UNKNOWN_REASON : reason;
        return scope == null || scope.isBlank() ? detail : scope + ": " + detail;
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
