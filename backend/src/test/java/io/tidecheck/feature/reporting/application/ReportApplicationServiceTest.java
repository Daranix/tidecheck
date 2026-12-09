package io.tidecheck.feature.reporting.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.reporting.domain.CodeReportModel;
import io.tidecheck.feature.reporting.domain.CodeReportSource;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.domain.ReportType;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.reporting.ports.out.CodeReportDataPort;
import io.tidecheck.feature.reporting.ports.out.ReportPdfRenderer;
import io.tidecheck.feature.reporting.ports.out.ReportTemplateRenderer;
import io.tidecheck.feature.reporting.ports.out.ScanReportDataPort;
import io.tidecheck.feature.reporting.support.ReportFixtures;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReportApplicationServiceTest {

    private FakeScanData scanData;
    private FakeCodeData codeData;
    private CapturingTemplate template;
    private CapturingPdf pdf;
    private ReportApplicationService service;

    @BeforeEach
    void setUp() {
        scanData = new FakeScanData(ReportFixtures.source());
        codeData = new FakeCodeData(ReportFixtures.codeSource());
        template = new CapturingTemplate();
        pdf = new CapturingPdf();
        service = new ReportApplicationService(
                scanData, codeData, () -> ReportFixtures.branding(), template, pdf);
    }

    @Test
    void rendersTheRequestedTypeAndLocaleThroughThePorts() {
        byte[] result = service.render(
                ReportFixtures.SCAN_JOB_ID, ReportType.TECHNICAL, Locale.forLanguageTag("es"));

        assertArrayEquals("pdf:html:body".getBytes(StandardCharsets.UTF_8), result);
        assertEquals(ReportFixtures.SCAN_JOB_ID, scanData.requestedId);
        assertTrue(template.model.technical());
        assertFalse(template.model.executive());
        assertEquals("es", template.model.locale());
        assertEquals("Informe técnico", template.model.title());
        assertEquals("Acme Security", template.model.branding().companyName());
        assertEquals("html:body", pdf.received);
    }

    @Test
    void defaultsToTheExecutiveReportInEnglish() {
        service.render(ReportFixtures.SCAN_JOB_ID, null, null);

        assertTrue(template.model.executive());
        assertFalse(template.model.technical());
        assertEquals("en", template.model.locale());
    }

    @Test
    void failsWithNotFoundWhenTheScanJobDoesNotExist() {
        scanData.source = null;

        assertThrows(ReportNotFoundException.class,
                () -> service.render(ReportFixtures.SCAN_JOB_ID, ReportType.EXECUTIVE, Locale.ENGLISH));
        assertFalse(pdf.called);
    }

    @Test
    void rejectsAMissingScanJobId() {
        assertThrows(IllegalArgumentException.class,
                () -> service.render(null, ReportType.EXECUTIVE, Locale.ENGLISH));
    }

    @Test
    void rendersACodeAnalysisReportThroughThePorts() {
        byte[] result = service.renderCodeAnalysis(
                ReportFixtures.CODE_REPOSITORY_ID,
                ReportFixtures.CODE_JOB_ID,
                ReportType.COMBINED,
                Locale.ENGLISH);

        assertArrayEquals("pdf:html:code".getBytes(StandardCharsets.UTF_8), result);
        assertEquals(ReportFixtures.CODE_REPOSITORY_ID, codeData.requestedRepository);
        assertEquals(ReportFixtures.CODE_JOB_ID, codeData.requestedJob);
        assertTrue(template.codeModel.combined());
        assertTrue(template.codeModel.executive());
        assertTrue(template.codeModel.technical());
        assertEquals("payments-service", template.codeModel.repositoryName());
        assertEquals(42, template.codeModel.fileCount());
        assertEquals("html:code", pdf.received);
    }

    @Test
    void failsWithNotFoundWhenTheCodeAnalysisJobDoesNotExist() {
        codeData.source = null;

        assertThrows(ReportNotFoundException.class, () -> service.renderCodeAnalysis(
                ReportFixtures.CODE_REPOSITORY_ID,
                ReportFixtures.CODE_JOB_ID,
                ReportType.EXECUTIVE,
                Locale.ENGLISH));
    }

    @Test
    void rejectsAMissingCodeAnalysisJobId() {
        assertThrows(IllegalArgumentException.class, () -> service.renderCodeAnalysis(
                ReportFixtures.CODE_REPOSITORY_ID, null, ReportType.EXECUTIVE, Locale.ENGLISH));
    }

    static final class FakeScanData implements ScanReportDataPort {
        ScanReportSource source;
        UUID requestedId;

        FakeScanData(ScanReportSource source) {
            this.source = source;
        }

        @Override
        public Optional<ScanReportSource> load(UUID scanJobId) {
            requestedId = scanJobId;
            return Optional.ofNullable(source);
        }
    }

    static final class FakeCodeData implements CodeReportDataPort {
        CodeReportSource source;
        UUID requestedRepository;
        UUID requestedJob;

        FakeCodeData(CodeReportSource source) {
            this.source = source;
        }

        @Override
        public Optional<CodeReportSource> load(UUID codeRepositoryId, UUID codeAnalysisJobId) {
            requestedRepository = codeRepositoryId;
            requestedJob = codeAnalysisJobId;
            return Optional.ofNullable(source);
        }
    }

    static final class CapturingTemplate implements ReportTemplateRenderer {
        ReportModel model;
        CodeReportModel codeModel;

        @Override
        public String render(ReportModel model) {
            this.model = model;
            return "html:body";
        }

        @Override
        public String render(CodeReportModel model) {
            this.codeModel = model;
            return "html:code";
        }
    }

    static final class CapturingPdf implements ReportPdfRenderer {
        String received;
        boolean called;

        @Override
        public byte[] render(String html) {
            received = html;
            called = true;
            return ("pdf:" + html).getBytes(StandardCharsets.UTF_8);
        }
    }
}
