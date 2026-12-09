package io.tidecheck.feature.reporting.adapters.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.reporting.application.ReportNotFoundException;
import io.tidecheck.feature.reporting.application.ReportUseCase;
import io.tidecheck.feature.reporting.domain.ReportType;
import jakarta.ws.rs.core.Response;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportResourceTest {

    private static final UUID JOB_ID = UUID.fromString("018f4c1e-7d2a-7c3b-9a4e-1f2d3c4b5a69");

    @Test
    void resolvesSupportedLocalesAndFallsBackToEnglish() {
        assertEquals(Locale.ENGLISH, ReportResource.resolveLocale(null));
        assertEquals(Locale.ENGLISH, ReportResource.resolveLocale("  "));
        assertEquals("es", ReportResource.resolveLocale("es-ES").getLanguage());
        assertEquals("es", ReportResource.resolveLocale("ES").getLanguage());
        assertEquals("en", ReportResource.resolveLocale("fr").getLanguage());
    }

    @Test
    void returnsThePdfWithAnAttachmentFilename() {
        ReportResource resource = new ReportResource((id, type, locale) -> {
            assertEquals(JOB_ID, id);
            assertEquals(ReportType.TECHNICAL, type);
            assertEquals("es", locale.getLanguage());
            return "%PDF-1.7".getBytes(StandardCharsets.ISO_8859_1);
        });

        Response response = resource.report(JOB_ID, "technical", "es");

        assertEquals(200, response.getStatus());
        assertEquals("application/pdf", response.getMediaType().toString());
        assertTrue(response.getHeaderString("Content-Disposition")
                .contains("tidecheck-technical-report-" + JOB_ID + ".pdf"));
    }

    @Test
    void rejectsAnUnknownReportTypeWithoutRendering() {
        ReportUseCase neverCalled = (id, type, locale) -> {
            throw new AssertionError("must not render");
        };

        Response response = new ReportResource(neverCalled).report(JOB_ID, "summary", "en");

        assertEquals(400, response.getStatus());
    }

    @Test
    void returnsNotFoundWhenTheScanJobDoesNotExist() {
        ReportUseCase missing = (id, type, locale) -> {
            throw new ReportNotFoundException(id);
        };

        assertEquals(404, new ReportResource(missing).report(JOB_ID, "executive", "en").getStatus());
    }
}
