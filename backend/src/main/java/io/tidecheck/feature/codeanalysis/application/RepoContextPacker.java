package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.RepoContextBundle;
import io.tidecheck.feature.codeanalysis.domain.SourceContent;
import io.tidecheck.feature.codeanalysis.domain.inventory.FileStats;
import io.tidecheck.feature.codeanalysis.domain.inventory.LanguageStats;
import io.tidecheck.feature.codeanalysis.domain.inventory.SourceInventory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * Packs an entire checked-out repository, its Semgrep findings, and optional linked container
 * image SBOM/CVE metadata into a single structured prompt payload (zero chunking, zero RAG).
 */
@UtilityClass
public class RepoContextPacker {

    public static final int DEFAULT_MAX_CHARS = 12_000_000;
    static final int MAX_SINGLE_FILE_CHARS = 512 * 1024;
    private static final int MIN_BUDGET_CHARS = 10_000;
    private static final int MAX_INDEX_LINES = 5000;
    private static final int MAX_SEMGREP_LINES = 500;
    private static final int MAX_SBOM_PACKAGES = 1000;
    private static final int MAX_IMAGE_FINDINGS = 500;

    private static final Set<String> SKIPPED_FILENAMES = Set.of(
            "package-lock.json",
            "yarn.lock",
            "pnpm-lock.yaml",
            "cargo.lock",
            "composer.lock",
            "poetry.lock",
            "gemfile.lock",
            "go.sum",
            "bun.lock",
            "bun.lockb");

    private static final List<String> SKIPPED_SUFFIXES = List.of(".min.js", ".min.css", ".map");

    public record SemgrepFindingSummary(
            String ruleId,
            String severity,
            String filePath,
            int startLine,
            int endLine,
            String message) {
    }

    public record LinkedImageContext(
            String imageReference,
            List<String> packages,
            List<String> findings) {
    }

    public static RepoContextBundle pack(
            Path sourceRoot,
            String repositoryName,
            String branch,
            String commit,
            List<SemgrepFindingSummary> semgrepFindings,
            LinkedImageContext linkedImage,
            int maxChars) {
        int effectiveMaxChars = maxChars <= 0 ? DEFAULT_MAX_CHARS : Math.max(MIN_BUDGET_CHARS, maxChars);
        SourceInventory inventory = CodeInventory.scan(sourceRoot);
        List<SemgrepFindingSummary> safeFindings = semgrepFindings == null ? List.of() : semgrepFindings;

        List<FileStats> eligibleFiles = new ArrayList<>();
        int excludedGeneratedCount = 0;
        for (FileStats file : inventory.files()) {
            if (isSkippedForContext(file.path())) {
                excludedGeneratedCount++;
            } else {
                eligibleFiles.add(file);
            }
        }

        Set<String> flaggedPaths = new LinkedHashSet<>();
        for (SemgrepFindingSummary finding : safeFindings) {
            if (finding.filePath() != null && !finding.filePath().isBlank()) {
                flaggedPaths.add(finding.filePath());
            }
        }

        List<FileStats> orderedFiles = orderFiles(eligibleFiles, flaggedPaths);
        long totalLines = eligibleFiles.stream().mapToLong(FileStats::lines).sum();

        StringBuilder out = new StringBuilder(Math.min(effectiveMaxChars, 131_072));
        appendHeader(
                out,
                repositoryName,
                branch,
                commit,
                eligibleFiles,
                totalLines,
                excludedGeneratedCount,
                safeFindings,
                linkedImage,
                effectiveMaxChars);

        out.append("=== SOURCE FILES ===\n");
        int includedFiles = 0;
        boolean anyFileTruncated = false;

        for (FileStats file : orderedFiles) {
            int remaining = effectiveMaxChars - out.length();
            String prefix = "=== FILE: " + file.path()
                    + " (" + file.language() + ", " + file.lines() + " lines) ===\n";
            String suffix = "\n\n";
            String truncMarker = "\n[... truncated at context budget ...]\n";
            int overhead = prefix.length() + suffix.length();
            if (remaining <= overhead + 16) {
                break;
            }
            int readLimit = Math.min(MAX_SINGLE_FILE_CHARS, remaining - overhead);
            SourceContent content = CodeSourceFiles.read(sourceRoot, file.path(), readLimit);
            if (content == null) {
                continue;
            }
            String body = content.text();
            boolean fileTruncated = content.truncated();
            if (fileTruncated && body.length() + overhead + truncMarker.length() <= remaining) {
                body = body + truncMarker;
            } else if (fileTruncated && body.length() > truncMarker.length() + 16) {
                body = body.substring(0, body.length() - truncMarker.length()) + truncMarker;
            }
            out.append(prefix).append(body).append(suffix);
            includedFiles++;
            if (fileTruncated) {
                anyFileTruncated = true;
            }
        }

        String promptContent = out.length() > effectiveMaxChars
                ? out.substring(0, effectiveMaxChars)
                : out.toString();
        int totalFiles = eligibleFiles.size();
        int skippedFiles = Math.max(0, totalFiles - includedFiles);
        boolean truncated = inventory.truncated() || skippedFiles > 0 || anyFileTruncated;
        int totalChars = promptContent.length();
        int estimatedTokens = (totalChars + 3) / 4;

        return RepoContextBundle.builder()
                .repositoryName(safeText(repositoryName, "repository"))
                .branch(safeText(branch, "main"))
                .commit(safeText(commit, "unknown"))
                .totalFiles(totalFiles)
                .includedFiles(includedFiles)
                .skippedFiles(skippedFiles)
                .totalLines(totalLines)
                .totalChars(totalChars)
                .estimatedTokens(estimatedTokens)
                .truncated(truncated)
                .semgrepFindingCount(safeFindings.size())
                .linkedImageReference(linkedImage == null ? null : linkedImage.imageReference())
                .linkedImageFindingCount(
                        linkedImage == null || linkedImage.findings() == null
                                ? 0
                                : linkedImage.findings().size())
                .linkedImagePackageCount(
                        linkedImage == null || linkedImage.packages() == null
                                ? 0
                                : linkedImage.packages().size())
                .promptContent(promptContent)
                .build();
    }

    static boolean isSkippedForContext(String path) {
        if (path == null || path.isBlank()) {
            return true;
        }
        String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        int lastSlash = normalized.lastIndexOf('/');
        String fileName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        if (SKIPPED_FILENAMES.contains(fileName)) {
            return true;
        }
        for (String suffix : SKIPPED_SUFFIXES) {
            if (fileName.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static List<FileStats> orderFiles(List<FileStats> eligibleFiles, Set<String> flaggedPaths) {
        List<FileStats> flagged = new ArrayList<>();
        List<FileStats> rest = new ArrayList<>();
        for (FileStats file : eligibleFiles) {
            if (flaggedPaths.contains(file.path())) {
                flagged.add(file);
            } else {
                rest.add(file);
            }
        }
        Comparator<FileStats> byPath = Comparator.comparing(FileStats::path);
        flagged.sort(byPath);
        rest.sort(byPath);
        List<FileStats> ordered = new ArrayList<>(eligibleFiles.size());
        ordered.addAll(flagged);
        ordered.addAll(rest);
        return ordered;
    }

    private static void appendHeader(
            StringBuilder out,
            String repositoryName,
            String branch,
            String commit,
            List<FileStats> eligibleFiles,
            long totalLines,
            int excludedGeneratedCount,
            List<SemgrepFindingSummary> semgrepFindings,
            LinkedImageContext linkedImage,
            int maxChars) {
        int headerCap = Math.max(2048, maxChars / 3);
        StringBuilder header = new StringBuilder();
        header.append("=== REPOSITORY CONTEXT (SINGLE-REQUEST WHOLE-REPO BUNDLE) ===\n");
        header.append("Repository: ").append(safeText(repositoryName, "repository")).append('\n');
        header.append("Branch: ").append(safeText(branch, "main")).append('\n');
        header.append("Commit: ").append(safeText(commit, "unknown")).append('\n');
        header.append("Eligible source files: ").append(eligibleFiles.size())
                .append(" (").append(totalLines).append(" lines");
        if (excludedGeneratedCount > 0) {
            header.append(", excluded ").append(excludedGeneratedCount).append(" lockfiles/minified files");
        }
        header.append(")\n\n");

        List<LanguageStats> languages = summarizeLanguages(eligibleFiles);
        if (!languages.isEmpty()) {
            header.append("=== LANGUAGES ===\n");
            for (LanguageStats lang : languages) {
                header.append("- ").append(lang.language()).append(": ")
                        .append(lang.files()).append(" files, ")
                        .append(lang.lines()).append(" lines\n");
            }
            header.append('\n');
        }

        header.append("=== FILE INDEX ===\n");
        int indexed = 0;
        for (FileStats file : eligibleFiles) {
            if (indexed >= MAX_INDEX_LINES || header.length() >= headerCap) {
                header.append("... (").append(eligibleFiles.size() - indexed).append(" more files)\n");
                break;
            }
            header.append("- ").append(file.path())
                    .append(" (").append(file.language()).append(", ")
                    .append(file.lines()).append(" lines)\n");
            indexed++;
        }
        header.append('\n');

        if (!semgrepFindings.isEmpty() && header.length() < headerCap) {
            header.append("=== LATEST SEMGREP FINDINGS (").append(semgrepFindings.size()).append(") ===\n");
            int shown = 0;
            for (SemgrepFindingSummary finding : semgrepFindings) {
                if (shown >= MAX_SEMGREP_LINES || header.length() >= headerCap) {
                    header.append("... (").append(semgrepFindings.size() - shown).append(" more findings)\n");
                    break;
                }
                header.append("- [").append(safeText(finding.severity(), "INFO")).append("] ")
                        .append(safeText(finding.ruleId(), "rule")).append(" at ")
                        .append(safeText(finding.filePath(), "unknown"))
                        .append(':').append(finding.startLine());
                if (finding.endLine() > finding.startLine()) {
                    header.append('-').append(finding.endLine());
                }
                if (finding.message() != null && !finding.message().isBlank()) {
                    header.append(" — ").append(finding.message().trim());
                }
                header.append('\n');
                shown++;
            }
            header.append('\n');
        }

        if (linkedImage != null && header.length() < headerCap) {
            header.append("=== LINKED CONTAINER IMAGE ===\n");
            header.append("Image: ").append(safeText(linkedImage.imageReference(), "unknown")).append('\n');
            List<String> packages = linkedImage.packages() == null ? List.of() : linkedImage.packages();
            header.append("SBOM packages (").append(packages.size()).append("):\n");
            int pkgShown = 0;
            for (String pkg : packages) {
                if (pkgShown >= MAX_SBOM_PACKAGES || header.length() >= headerCap) {
                    header.append("... (").append(packages.size() - pkgShown).append(" more packages)\n");
                    break;
                }
                header.append("- ").append(pkg).append('\n');
                pkgShown++;
            }
            List<String> imgFindings = linkedImage.findings() == null ? List.of() : linkedImage.findings();
            header.append("Active container findings (").append(imgFindings.size()).append("):\n");
            int cveShown = 0;
            for (String cve : imgFindings) {
                if (cveShown >= MAX_IMAGE_FINDINGS || header.length() >= headerCap) {
                    header.append("... (").append(imgFindings.size() - cveShown).append(" more findings)\n");
                    break;
                }
                header.append("- ").append(cve).append('\n');
                cveShown++;
            }
            header.append('\n');
        }

        if (header.length() > maxChars - 128) {
            out.append(header, 0, Math.max(0, maxChars - 128)).append('\n');
        } else {
            out.append(header);
        }
    }

    private static List<LanguageStats> summarizeLanguages(List<FileStats> files) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (FileStats file : files) {
            int[] pair = counts.computeIfAbsent(file.language(), ignored -> new int[2]);
            pair[0] += 1;
            pair[1] += file.lines();
        }
        return counts.entrySet().stream()
                .map(entry -> new LanguageStats(entry.getKey(), entry.getValue()[0], entry.getValue()[1]))
                .sorted(Comparator.comparingLong(LanguageStats::lines)
                        .reversed()
                        .thenComparing(LanguageStats::language))
                .toList();
    }

    private static String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
