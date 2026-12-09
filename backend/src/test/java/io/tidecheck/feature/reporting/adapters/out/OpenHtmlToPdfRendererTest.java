package io.tidecheck.feature.reporting.adapters.out;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.qute.Engine;
import io.quarkus.qute.ReflectionValueResolver;
import io.tidecheck.feature.reporting.domain.ReportLabels;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.domain.ReportType;
import io.tidecheck.feature.reporting.support.ReportFixtures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class OpenHtmlToPdfRendererTest {

    private final QuteReportTemplateRenderer templateRenderer = new QuteReportTemplateRenderer(
            Engine.builder().addDefaults().addValueResolver(new ReflectionValueResolver()).build());
    private final OpenHtmlToPdfRenderer renderer = new OpenHtmlToPdfRenderer();

    @Test
    void rendersTheThreeReportTypesAsPdfsWithTheExpectedText() throws IOException {
        for (ReportType type : ReportType.values()) {
            String text = extractText(type);
            assertTrue(text.contains("CVE-2024-0001"), type + " should contain the CVE id");
            assertTrue(text.contains("nginx:1.27"), type + " should contain the image reference");
            if (type.includesExecutive()) {
                assertTrue(text.contains("Executive summary"), type + " should contain the summary");
            }
            if (type.includesTechnical()) {
                assertTrue(text.contains("Technical details"), type + " should contain the findings");
            }
            if (type == ReportType.COMBINED) {
                assertTrue(text.contains("Table of contents"), "combined should contain the TOC");
            }
        }
    }

    private String extractText(ReportType type) throws IOException {
        ReportModel model = ReportModel.of(
                ReportFixtures.source(),
                ReportFixtures.branding(),
                ReportLabels.forLocale(Locale.ENGLISH),
                type,
                Locale.ENGLISH,
                Instant.parse("2026-01-02T08:30:00Z"));

        byte[] pdf = renderer.render(templateRenderer.render(model));

        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.ISO_8859_1));
        try (PDDocument document = PDDocument.load(pdf)) {
            assertTrue(document.getNumberOfPages() >= 1);
            if (type == ReportType.COMBINED) {
                assertTrue(document.getNumberOfPages() >= 3, "combined report spans cover, TOC and content");
            }
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    void rejectsEmptyHtml() {
        assertThrows(IllegalArgumentException.class, () -> renderer.render(" "));
    }
}
