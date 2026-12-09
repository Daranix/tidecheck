package io.tidecheck.feature.reporting.adapters.out;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.qute.Engine;
import io.quarkus.qute.ReflectionValueResolver;
import io.tidecheck.feature.reporting.domain.CodeReportModel;
import io.tidecheck.feature.reporting.domain.ReportLabels;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.domain.ReportType;
import io.tidecheck.feature.reporting.support.ReportFixtures;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class QuteReportTemplateRendererTest {

    private final QuteReportTemplateRenderer renderer = new QuteReportTemplateRenderer(
            Engine.builder().addDefaults().addValueResolver(new ReflectionValueResolver()).build());

    private ReportModel model(ReportType type, Locale locale) {
        return ReportModel.of(
                ReportFixtures.source(),
                ReportFixtures.branding(),
                ReportLabels.forLocale(locale),
                type,
                locale,
                Instant.parse("2026-01-02T08:30:00Z"));
    }

    @Test
    void rendersExecutiveSectionsAndKeepsStylesheetBraces() {
        String html = renderer.render(model(ReportType.EXECUTIVE, Locale.ENGLISH));

        assertTrue(html.contains("Executive report"));
        assertTrue(html.contains("CVE-2024-0001"));
        assertTrue(html.contains("sev-critical"));
        assertTrue(html.contains("Acme Security"));
        // The CSS reached the document unescaped and with its braces intact.
        assertTrue(html.contains("@page {"));
        assertTrue(html.contains("counter(page)"));
        assertFalse(html.contains("&lt;"));
        // The accent token was replaced by the configured color.
        assertTrue(html.contains("#123456"));
        assertFalse(html.contains("__ACCENT__"));
    }

    @Test
    void rendersTechnicalSectionsOnlyForTechnicalAndCombined() {
        String executive = renderer.render(model(ReportType.EXECUTIVE, Locale.ENGLISH));
        assertFalse(executive.contains("id=\"findings\""));

        String technical = renderer.render(model(ReportType.TECHNICAL, Locale.ENGLISH));
        assertTrue(technical.contains("id=\"findings\""));
        assertFalse(technical.contains("id=\"summary\""));

        String combined = renderer.render(model(ReportType.COMBINED, Locale.ENGLISH));
        assertTrue(combined.contains("id=\"findings\""));
        assertTrue(combined.contains("id=\"summary\""));
        assertTrue(combined.contains("Table of contents"));
        assertTrue(combined.contains("target-counter"));
    }

    @Test
    void rendersSpanishLabelsWhenLocaleIsSpanish() {
        String html = renderer.render(model(ReportType.EXECUTIVE, Locale.forLanguageTag("es")));

        assertTrue(html.contains("Informe ejecutivo"));
        assertTrue(html.contains("Hallazgos por severidad"));
        assertTrue(html.contains("lang=\"es\""));
    }

    @Test
    void rendersCodeReportsWithFindingsSnippetsAndSpanishLabels() {
        CodeReportModel model = CodeReportModel.of(
                ReportFixtures.codeSource(),
                ReportFixtures.branding(),
                ReportLabels.forLocale(Locale.forLanguageTag("es")),
                ReportType.COMBINED,
                Locale.forLanguageTag("es"),
                Instant.parse("2026-01-02T08:30:00Z"));

        String html = renderer.render(model);

        assertTrue(html.contains("Repositorio de código"));
        assertTrue(html.contains("payments-service"));
        assertTrue(html.contains("java.lang.security.audit.xxe"));
        assertTrue(html.contains("src/main/java/App.java:10-12"));
        assertTrue(html.contains("<pre class=\"snippet\">DocumentBuilderFactory.newInstance();</pre>"));
        assertTrue(html.contains("Índice"));
        // The finding without a message or snippet must not leak Qute's null marker.
        assertFalse(html.contains("NOT_FOUND"));
    }

    @Test
    void rendersTheCodeExecutiveAndTechnicalSectionsAccordingToType() {
        String executive = renderer.render(codeModel(ReportType.EXECUTIVE));
        assertTrue(executive.contains("id=\"summary\""));
        assertFalse(executive.contains("id=\"findings\""));

        String technical = renderer.render(codeModel(ReportType.TECHNICAL));
        assertTrue(technical.contains("id=\"findings\""));
        assertFalse(technical.contains("id=\"summary\""));

        String combined = renderer.render(codeModel(ReportType.COMBINED));
        assertTrue(combined.contains("id=\"findings\""));
        assertTrue(combined.contains("id=\"summary\""));
        assertTrue(combined.contains("Table of contents"));
    }

    private CodeReportModel codeModel(ReportType type) {
        return CodeReportModel.of(
                ReportFixtures.codeSource(),
                ReportFixtures.branding(),
                ReportLabels.forLocale(Locale.ENGLISH),
                type,
                Locale.ENGLISH,
                Instant.parse("2026-01-02T08:30:00Z"));
    }
}
