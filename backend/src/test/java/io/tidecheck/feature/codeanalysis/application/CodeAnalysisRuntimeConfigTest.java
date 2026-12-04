package io.tidecheck.feature.codeanalysis.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class CodeAnalysisRuntimeConfigTest {

    @Test
    void definesEnvironmentOverridesAndSafeDefaultsForAnalysisLimits() throws IOException {
        Properties properties = new Properties();
        try (var input = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            properties.load(input);
        }

        assertEquals(
                "${TIDECHECK_CODE_ANALYSIS_TIMEOUT:PT10M}",
                properties.getProperty("tidecheck.code-analysis.timeout"));
        assertEquals(
                "${TIDECHECK_CODE_ANALYSIS_MAX_FILE_BYTES:524288000}",
                properties.getProperty("tidecheck.code-analysis.max-file-bytes"));
    }
}
