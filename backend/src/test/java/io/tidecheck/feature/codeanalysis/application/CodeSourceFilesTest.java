package io.tidecheck.feature.codeanalysis.application;

import io.tidecheck.feature.codeanalysis.domain.SourceContent;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodeSourceFilesTest {

    @TempDir
    Path root;

    @Test
    void readsTheWholeFileAndDropsAByteOrderMark() throws IOException {
        Files.createDirectories(root.resolve("src"));
        Files.writeString(
                root.resolve("src/auth.ts"),
                "\uFEFFconst token = eval(input)\n",
                StandardCharsets.UTF_8);

        SourceContent content = CodeSourceFiles.read(root, "src/auth.ts", 4096);

        assertEquals("const token = eval(input)\n", content.text());
        assertFalse(content.truncated());
    }

    @Test
    void truncatesAtTheCharacterLimitAndSaysSo() throws IOException {
        Files.writeString(root.resolve("big.ts"), "0123456789".repeat(4), StandardCharsets.UTF_8);

        SourceContent content = CodeSourceFiles.read(root, "big.ts", 10);

        assertEquals("0123456789", content.text());
        assertTrue(content.truncated());
    }

    @Test
    void refusesPathsOutsideTheCheckout() throws IOException {
        Files.writeString(root.resolve("inside.ts"), "ok", StandardCharsets.UTF_8);

        assertNull(CodeSourceFiles.read(root, "../outside.ts", 1024));
        assertNull(CodeSourceFiles.read(root, "missing.ts", 1024));
        assertNull(CodeSourceFiles.read(root, "inside.ts", 0));
    }
}
