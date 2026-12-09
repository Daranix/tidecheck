package io.tidecheck.feature.reporting.adapters.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.reporting.application.CodeReportUseCase;
import io.tidecheck.feature.reporting.application.ReportNotFoundException;
import io.tidecheck.feature.reporting.domain.ReportType;
import jakarta.ws.rs.core.Response;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CodeReportResourceTest {

    private static final UUID REPOSITORY_ID = UUID.fromString("018f4c1e-8a1b-7c3b-9a4e-2f3d4c5b6a70");
    private static final UUID JOB_ID = UUID.fromString("018f4c1e-9b2c-7c3b-9a4e-3f4d5c6b7a71");

    @Test
    void returnsThePdfWithAnAttachmentFilename() {
        CodeReportResource resource = new CodeReportResource((repositoryId, jobId, type, locale) -> {
            assertEquals(REPOSITORY_ID, repositoryId);
            assertEquals(JOB_ID, jobId);
            assertEquals(ReportType.COMBINED, type);
            assertEquals("es", locale.getLanguage());
            return "%PDF-1.7".getBytes(StandardCharsets.ISO_8859_1);
        });

        Response response = resource.report(REPOSITORY_ID, JOB_ID, "combined", "es");

        assertEquals(200, response.getStatus());
        assertEquals("application/pdf", response.getMediaType().toString());
        assertTrue(response.getHeaderString("Content-Disposition")
                .contains("tidecheck-code-combined-report-" + JOB_ID + ".pdf"));
    }

    @Test
    void rejectsAnUnknownReportTypeWithoutRendering() {
        CodeReportUseCase neverCalled = (repositoryId, jobId, type, locale) -> {
            throw new AssertionError("must not render");
        };

        assertEquals(400, new CodeReportResource(neverCalled).report(REPOSITORY_ID, JOB_ID, "nope", "en").getStatus());
    }

    @Test
    void returnsNotFoundWhenTheAnalysisDoesNotBelongToTheRepository() {
        CodeReportUseCase missing = (repositoryId, jobId, type, locale) -> {
            throw new ReportNotFoundException("Code analysis job", jobId);
        };

        assertEquals(404, new CodeReportResource(missing)
                .report(REPOSITORY_ID, JOB_ID, "executive", "en")
                .getStatus());
    }
}
