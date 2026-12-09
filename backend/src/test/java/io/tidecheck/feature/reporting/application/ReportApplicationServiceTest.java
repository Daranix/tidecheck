package io.tidecheck.feature.reporting.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.feature.reporting.domain.Branding;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.domain.ReportType;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.reporting.ports.out.ReportBrandingPort;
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
    private CapturingTemplate template;
    private CapturingPdf pdf;
    private ReportApplicationService service;

    @BeforeEach
    void setUp() {
        scanData = new FakeScanData(ReportFixtures.source());
        template = new CapturingTemplate();
        pdf = new CapturingPdf();
        service = new ReportApplicationService(
                scanData, () -> ReportFixtures.branding(), template, pdf);
    }

    @Test
    void rendersTheRequestedTypeAndLocaleThroughThePorts() {
        byte[] result = service.render(ReportFixtures.SCAN_JOB_ID, ReportType.TECHNICAL, Locale.forLanguageTag("es"));

        assertArrayEquals("pdf:rendered".getBytes(StandardCharsets.UTF_8), result);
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

    static final class CapturingTemplate implements ReportTemplateRenderer {
        ReportModel model;

        @Override
        public String render(ReportModel model) {
            this.model = model;
            return "html:body";
        }
    }

    static final class CapturingPdf implements ReportPdfRenderer {
        String received;
        boolean called;

        @Override
        public byte[] render(String html) {
            received = html;
            called = true;
            return "pdf:rendered".getBytes(StandardCharsets.UTF_8);
        }
    }
}
