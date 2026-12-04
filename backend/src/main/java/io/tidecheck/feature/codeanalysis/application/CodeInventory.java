package io.tidecheck.feature.codeanalysis.application;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Snapshot of the source tree that was analysed: which files exist, how large they are, and in
 * which language they are written.
 *
 * <p>The inventory is deliberately best-effort: unreadable files are skipped and an unreadable
 * directory never fails the analysis. It is also bounded so a huge checkout cannot turn a scan
 * into a multi-minute disk walk.
 */
public final class CodeInventory {

    /** Files beyond this count are not listed; the caller reports the truncation. */
    public static final int MAX_FILES = 5000;

    /** Bytes read per file when counting lines; larger files are counted up to this boundary. */
    private static final long MAX_COUNTED_BYTES = 2L * 1024 * 1024;

    private static final Set<String> SKIPPED_DIRECTORIES = Set.of(
            ".git", ".hg", ".svn", ".idea", ".gradle", ".mvn", ".venv", "venv", "__pycache__",
            "node_modules", "bower_components", "vendor", "target", "build", "dist", "out",
            "coverage", ".next", ".nuxt", ".svelte-kit", ".turbo", ".cache", "bin", "obj",
            ".terraform", "Pods", "DerivedData");

    private static final Map<String, String> LANGUAGES = languageByExtension();

    private CodeInventory() {
    }

    public record FileStats(String path, String language, int lines) {
    }

    public record LanguageStats(String language, int files, long lines) {
    }

    public record Inventory(
            int fileCount,
            long lineCount,
            boolean truncated,
            List<LanguageStats> languages,
            List<FileStats> files) {

        public static Inventory empty() {
            return new Inventory(0, 0, false, List.of(), List.of());
        }
    }

    public static Inventory scan(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return Inventory.empty();
        }
        List<FileStats> files = new ArrayList<>();
        boolean truncated = false;
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path path : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(path) || isSkipped(root, path)) {
                    continue;
                }
                String language = languageOf(path);
                if (language == null) {
                    continue;
                }
                if (files.size() >= MAX_FILES) {
                    truncated = true;
                    break;
                }
                files.add(new FileStats(relative(root, path), language, countLines(path)));
            }
        } catch (IOException | RuntimeException exception) {
            // Best-effort: keep whatever was collected before the failure.
            truncated = truncated || files.size() >= MAX_FILES;
        }
        files.sort(Comparator.comparing(FileStats::path));
        return summarize(files, truncated);
    }

    static Inventory summarize(List<FileStats> files, boolean truncated) {
        Map<String, int[]> aggregated = new HashMap<>();
        long lineTotal = 0;
        for (FileStats file : files) {
            int[] counts = aggregated.computeIfAbsent(file.language(), ignored -> new int[2]);
            counts[0] += 1;
            counts[1] += file.lines();
            lineTotal += file.lines();
        }
        List<LanguageStats> languages = aggregated.entrySet().stream()
                .map(entry -> new LanguageStats(
                        entry.getKey(), entry.getValue()[0], entry.getValue()[1]))
                .sorted(Comparator.comparingLong(LanguageStats::lines)
                        .reversed()
                        .thenComparing(LanguageStats::language))
                .toList();
        return new Inventory(files.size(), lineTotal, truncated, languages, List.copyOf(files));
    }

    /** Maps a file name to a display language, or {@code null} when it is not a source file. */
    public static String languageOf(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (lowerName.equals("dockerfile") || lowerName.startsWith("dockerfile.")) {
            return "Dockerfile";
        }
        if (lowerName.equals("makefile") || lowerName.equals("gnumakefile")) {
            return "Makefile";
        }
        int dot = lowerName.lastIndexOf('.');
        if (dot < 0 || dot == lowerName.length() - 1) {
            return null;
        }
        return LANGUAGES.get(lowerName.substring(dot + 1));
    }

    private static boolean isSkipped(Path root, Path file) {
        Path relative = root.relativize(file);
        for (Path part : relative) {
            if (SKIPPED_DIRECTORIES.contains(part.toString())) {
                return true;
            }
        }
        return false;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static int countLines(Path file) {
        byte[] buffer = new byte[64 * 1024];
        long read = 0;
        int lines = 0;
        boolean lastWasNewline = true;
        try (InputStream input = Files.newInputStream(file)) {
            int bytes;
            while (read < MAX_COUNTED_BYTES && (bytes = input.read(buffer)) != -1) {
                int limit = (int) Math.min(bytes, MAX_COUNTED_BYTES - read);
                for (int index = 0; index < limit; index++) {
                    if (buffer[index] == '\n') {
                        lines++;
                        lastWasNewline = true;
                    } else {
                        lastWasNewline = false;
                    }
                }
                read += limit;
            }
        } catch (IOException | RuntimeException exception) {
            return 0;
        }
        return lastWasNewline ? lines : lines + 1;
    }

    private static Map<String, String> languageByExtension() {
        Map<String, String> languages = new HashMap<>();
        put(languages, "Java", "java");
        put(languages, "Kotlin", "kt", "kts");
        put(languages, "Groovy", "groovy", "gradle");
        put(languages, "Scala", "scala");
        put(languages, "JavaScript", "js", "mjs", "cjs", "jsx");
        put(languages, "TypeScript", "ts", "tsx", "mts", "cts");
        put(languages, "Vue", "vue");
        put(languages, "Svelte", "svelte");
        put(languages, "HTML", "html", "htm");
        put(languages, "CSS", "css", "scss", "sass", "less");
        put(languages, "JSON", "json", "jsonc");
        put(languages, "YAML", "yml", "yaml");
        put(languages, "XML", "xml", "xsd");
        put(languages, "Markdown", "md", "mdx");
        put(languages, "SQL", "sql");
        put(languages, "Python", "py");
        put(languages, "Ruby", "rb");
        put(languages, "PHP", "php");
        put(languages, "Go", "go");
        put(languages, "Rust", "rs");
        put(languages, "C", "c", "h");
        put(languages, "C++", "cc", "cpp", "cxx", "hpp", "hxx", "hh");
        put(languages, "C#", "cs");
        put(languages, "Swift", "swift");
        put(languages, "Objective-C", "m", "mm");
        put(languages, "Dart", "dart");
        put(languages, "Shell", "sh", "bash", "zsh");
        put(languages, "PowerShell", "ps1", "psm1");
        put(languages, "Terraform", "tf", "tfvars");
        put(languages, "Protocol Buffers", "proto");
        put(languages, "Lua", "lua");
        put(languages, "Elixir", "ex", "exs");
        put(languages, "Erlang", "erl", "hrl");
        put(languages, "Haskell", "hs");
        put(languages, "Clojure", "clj", "cljs");
        put(languages, "R", "r");
        put(languages, "Julia", "jl");
        put(languages, "Perl", "pl", "pm");
        put(languages, "Zig", "zig");
        put(languages, "Nim", "nim");
        put(languages, "TOML", "toml");
        put(languages, "Properties", "properties");
        return Map.copyOf(languages);
    }

    private static void put(Map<String, String> languages, String language, String... extensions) {
        for (String extension : extensions) {
            languages.put(extension, language);
        }
    }
}
