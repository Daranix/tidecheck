package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.SourceContent;
import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a source file from an analysis checkout so the UI can show it after the checkout is gone.
 *
 * <p>The read is bounded on purpose: a run stores at most a few hundred kilobytes per flagged file,
 * so a repository full of large generated sources cannot balloon the database.
 */
public final class CodeSourceFiles {

    private static final char BOM = '\uFEFF';

    private CodeSourceFiles() {
    }

    /**
     * Reads at most {@code maxChars} characters of {@code filePath} inside {@code sourceRoot}.
     * Returns {@code null} when the path escapes the checkout, is not a regular file, or cannot be
     * read, and marks the result as truncated when the file is longer than the limit.
     */
    public static SourceContent read(Path sourceRoot, String filePath, int maxChars) {
        if (sourceRoot == null || filePath == null || filePath.isBlank() || maxChars <= 0) {
            return null;
        }
        Path root = sourceRoot.toAbsolutePath().normalize();
        Path path;
        try {
            path = root.resolve(filePath).normalize();
        } catch (RuntimeException exception) {
            return null;
        }
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            return null;
        }

        StringBuilder text = new StringBuilder(Math.min(maxChars, 8192));
        char[] buffer = new char[8192];
        boolean truncated = false;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                int remaining = maxChars - text.length();
                if (read > remaining) {
                    text.append(buffer, 0, remaining);
                    truncated = true;
                    break;
                }
                text.append(buffer, 0, read);
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        }

        if (!text.isEmpty() && text.charAt(0) == BOM) {
            text.deleteCharAt(0);
        }
        return new SourceContent(text.toString(), truncated);
    }
}
