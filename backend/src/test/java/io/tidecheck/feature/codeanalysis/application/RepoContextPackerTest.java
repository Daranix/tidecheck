package io.tidecheck.feature.codeanalysis.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.LinkedImageContext;
import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.SemgrepFindingSummary;
import io.tidecheck.feature.codeanalysis.domain.RepoContextBundle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoContextPackerTest {

    @TempDir
    Path root;

    @Test
    void packsSourceFilesPrioritizesSemgrepAndExcludesLockfilesAndSkippedDirs() throws IOException {
        write("src/main/App.java", "public class App { String ok() { return \"hi\"; } }\n");
        write("src/main/AuthFilter.java", "public class AuthFilter { void check() {} }\n");
        write("frontend/app.ts", "export const ready = true\n");
        write("package-lock.json", "{\"lockfileVersion\":3}\n");
        write("frontend/dist/bundle.min.js", "console.log(1)\n");
        write("node_modules/lib/index.js", "module.exports = {}\n");
        write(".git/config.json", "{\"secret\":\"ignore\"}\n");

        List<SemgrepFindingSummary> findings = List.of(
                new SemgrepFindingSummary(
                        "java.lang.security.audit.auth-bypass",
                        "HIGH",
                        "src/main/AuthFilter.java",
                        1,
                        1,
                        "Missing auth check"));
        LinkedImageContext image = new LinkedImageContext(
                "ghcr.io/acme/app:1.0",
                List.of("openssl@3.0.1 (apk)", "curl@8.5.0 (apk)"),
                List.of("[CRITICAL] CVE-2026-0001 in openssl@3.0.1 (fix: 3.0.2) via trivy"));

        RepoContextBundle bundle = RepoContextPacker.pack(
                root,
                "tidecheck-demo",
                "main",
                "abc123456789",
                findings,
                image,
                RepoContextPacker.DEFAULT_MAX_CHARS);

        assertEquals("tidecheck-demo", bundle.repositoryName());
        assertEquals("main", bundle.branch());
        assertEquals("abc123456789", bundle.commit());
        assertEquals(3, bundle.totalFiles());
        assertEquals(3, bundle.includedFiles());
        assertEquals(0, bundle.skippedFiles());
        assertFalse(bundle.truncated());
        assertEquals(1, bundle.semgrepFindingCount());
        assertEquals("ghcr.io/acme/app:1.0", bundle.linkedImageReference());
        assertEquals(1, bundle.linkedImageFindingCount());
        assertEquals(2, bundle.linkedImagePackageCount());
        assertTrue(bundle.estimatedTokens() > 0);
        assertEquals(bundle.promptContent().length(), bundle.totalChars());

        String prompt = bundle.promptContent();
        assertTrue(prompt.contains("Missing auth check"));
        assertTrue(prompt.contains("CVE-2026-0001"));
        assertTrue(prompt.contains("openssl@3.0.1 (apk)"));
        assertFalse(prompt.contains("lockfileVersion"));
        assertFalse(prompt.contains("bundle.min.js"));
        assertFalse(prompt.contains("node_modules"));
        assertFalse(prompt.contains(".git/config.json"));

        int authPos = prompt.indexOf("=== FILE: src/main/AuthFilter.java");
        int frontendPos = prompt.indexOf("=== FILE: frontend/app.ts");
        int appPos = prompt.indexOf("=== FILE: src/main/App.java");
        assertTrue(authPos > 0);
        assertTrue(authPos < frontendPos, "Semgrep-flagged file must be packed before unflagged files");
        assertTrue(authPos < appPos);
    }

    @Test
    void enforcesMaxCharsBudgetAndMarksBundleTruncatedWhenFilesDoNotFit() throws IOException {
        write("a.java", "class A {\n" + "  int x = 1;\n".repeat(400) + "}\n");
        write("b.java", "class B {\n" + "  int y = 2;\n".repeat(400) + "}\n");
        write("c.java", "class C {\n" + "  int z = 3;\n".repeat(400) + "}\n");

        RepoContextBundle bundle = RepoContextPacker.pack(
                root,
                "large-repo",
                "main",
                "def456",
                List.of(),
                null,
                10_000);

        assertTrue(bundle.totalChars() <= 10_000);
        assertTrue(bundle.truncated());
        assertEquals(3, bundle.totalFiles());
        assertTrue(bundle.includedFiles() < 3 || bundle.promptContent().contains("truncated at context budget"));
    }

    private void write(String relativePath, String content) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
