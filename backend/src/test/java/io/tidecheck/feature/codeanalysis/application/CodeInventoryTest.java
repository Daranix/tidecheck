package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.inventory.SourceInventory;
import io.tidecheck.feature.codeanalysis.domain.inventory.LanguageStats;
import io.tidecheck.feature.codeanalysis.domain.inventory.FileStats;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodeInventoryTest {

    @TempDir
    Path root;

    @Test
    void listsSourceFilesWithLanguageAndLines() throws IOException {
        write("src/main/App.java", "class App {\n}\n");
        write("src/main/view.ts", "const a = 1\nconst b = 2\n");
        write("README.md", "no trailing newline");
        write("Dockerfile", "FROM scratch\n");

        SourceInventory inventory = CodeInventory.scan(root);

        assertEquals(4, inventory.fileCount());
        assertEquals(List.of(
                "Dockerfile",
                "README.md",
                "src/main/App.java",
                "src/main/view.ts"),
                inventory.files().stream().map(FileStats::path).toList());
        assertEquals("Java", inventory.files().get(2).language());
        assertEquals(2, inventory.files().get(2).lines());
        assertEquals(2, inventory.files().get(3).lines());
        assertEquals(1, inventory.files().get(1).lines(), "a last line without newline still counts");
        assertEquals(6, inventory.lineCount());
        assertFalse(inventory.truncated());
    }

    @Test
    void skipsDependencyAndBuildDirectories() throws IOException {
        write("src/app.py", "print(1)\n");
        write("node_modules/pkg/index.js", "module.exports = 1\n");
        write("target/classes/App.class.java", "class App {}\n");
        write(".git/config.json", "{}\n");
        write("vendor/lib.go", "package lib\n");

        SourceInventory inventory = CodeInventory.scan(root);

        assertEquals(1, inventory.fileCount());
        assertEquals("src/app.py", inventory.files().get(0).path());
    }

    @Test
    void ignoresUnknownExtensionsAndBinaries() throws IOException {
        write("image.png", "not really a png");
        write("archive.zip", "zip");
        write("notes", "plain text without extension");
        write("main.go", "package main\n");

        SourceInventory inventory = CodeInventory.scan(root);

        assertEquals(1, inventory.fileCount());
        assertEquals("Go", inventory.files().get(0).language());
    }

    @Test
    void aggregatesLanguagesByLines() throws IOException {
        write("a/A.java", "1\n2\n3\n");
        write("b/B.java", "1\n");
        write("c/C.ts", "1\n2\n");

        SourceInventory inventory = CodeInventory.scan(root);

        assertEquals(2, inventory.languages().size());
        assertEquals(new LanguageStats("Java", 2, 4), inventory.languages().get(0));
        assertEquals(new LanguageStats("TypeScript", 1, 2), inventory.languages().get(1));
    }

    @Test
    void countsFilesLargerThanTwoMebibytesCompletely() throws IOException {
        int lineCount = 300_000;
        Path file = root.resolve("generated/Huge.java");
        Files.createDirectories(file.getParent());
        try (var writer = Files.newBufferedWriter(file)) {
            for (int line = 0; line < lineCount; line++) {
                writer.write("0123456789\n");
            }
        }
        assertTrue(Files.size(file) > 2L * 1024 * 1024, "fixture must exceed the old per-file cap");

        SourceInventory inventory = CodeInventory.scan(root);

        assertEquals(1, inventory.fileCount());
        assertEquals(lineCount, inventory.files().get(0).lines());
        assertEquals(lineCount, inventory.lineCount(), "the total counts every line of the file");
        assertEquals(new LanguageStats("Java", 1, lineCount), inventory.languages().get(0));
        assertFalse(inventory.truncated(), "a fully counted file is not truncated");
    }

    @Test
    void reportsTruncationWithoutDroppingTheSummary() {
        List<FileStats> files = List.of(
                new FileStats("a.java", "Java", 10),
                new FileStats("b.ts", "TypeScript", 5));

        SourceInventory inventory = CodeInventory.summarize(files, true);

        assertTrue(inventory.truncated());
        assertEquals(2, inventory.fileCount());
        assertEquals(15, inventory.lineCount());
    }

    @Test
    void mapsSpecialFileNamesAndExtensions() {
        assertEquals("Dockerfile", CodeInventory.languageOf(Path.of("Dockerfile")));
        assertEquals("Dockerfile", CodeInventory.languageOf(Path.of("dockerfile.dev")));
        assertEquals("Makefile", CodeInventory.languageOf(Path.of("Makefile")));
        assertEquals("Vue", CodeInventory.languageOf(Path.of("App.vue")));
        assertEquals("C#", CodeInventory.languageOf(Path.of("Program.CS")));
        assertNull(CodeInventory.languageOf(Path.of("LICENSE")));
        assertNull(CodeInventory.languageOf(Path.of("file.")));
    }

    @Test
    void returnsAnEmptyInventoryForAMissingDirectory() {
        SourceInventory inventory = CodeInventory.scan(root.resolve("does-not-exist"));

        assertEquals(0, inventory.fileCount());
        assertEquals(0, inventory.lineCount());
        assertTrue(inventory.files().isEmpty());
        assertTrue(inventory.languages().isEmpty());
    }

    private void write(String relativePath, String content) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
