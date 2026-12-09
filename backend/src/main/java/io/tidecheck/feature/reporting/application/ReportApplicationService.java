package io.tidecheck.feature.reporting.application;

import io.tidecheck.feature.reporting.domain.CodeReportModel;
import io.tidecheck.feature.reporting.domain.CodeReportSource;
import io.tidecheck.feature.reporting.domain.ReportLabels;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.domain.ReportType;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.reporting.ports.out.CodeReportDataPort;
import io.tidecheck.feature.reporting.ports.out.ReportBrandingPort;
import io.tidecheck.feature.reporting.ports.out.ReportPdfRenderer;
import io.tidecheck.feature.reporting.ports.out.ReportTemplateRenderer;
import io.tidecheck.feature.reporting.ports.out.ScanReportDataPort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Application service: loads the persisted state, builds the model, renders HTML and converts to PDF. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ReportApplicationService implements ReportUseCase, CodeReportUseCase {

    private final ScanReportDataPort scanData;
    private final CodeReportDataPort codeData;
    private final ReportBrandingPort branding;
    private final ReportTemplateRenderer templateRenderer;
    private final ReportPdfRenderer pdfRenderer;

    @Override
    public byte[] render(UUID scanJobId, ReportType type, Locale locale) {
        if (scanJobId == null) {
            throw new IllegalArgumentException("scanJobId is required");
        }
        ReportType effectiveType = type == null ? ReportType.EXECUTIVE : type;
        Locale effectiveLocale = locale == null ? Locale.ENGLISH : locale;
        ScanReportSource source = scanData.load(scanJobId)
                .orElseThrow(() -> new ReportNotFoundException(scanJobId));
        ReportModel model = ReportModel.of(
                source,
                branding.current(),
                ReportLabels.forLocale(effectiveLocale),
                effectiveType,
                effectiveLocale,
                Instant.now());
        return pdfRenderer.render(templateRenderer.render(model));
    }

    @Override
    public byte[] renderCodeAnalysis(
            UUID codeRepositoryId,
            UUID codeAnalysisJobId,
            ReportType type,
            Locale locale) {
        if (codeAnalysisJobId == null) {
            throw new IllegalArgumentException("codeAnalysisJobId is required");
        }
        ReportType effectiveType = type == null ? ReportType.EXECUTIVE : type;
        Locale effectiveLocale = locale == null ? Locale.ENGLISH : locale;
        CodeReportSource source = codeData.load(codeRepositoryId, codeAnalysisJobId)
                .orElseThrow(() -> new ReportNotFoundException("Code analysis job", codeAnalysisJobId));
        CodeReportModel model = CodeReportModel.of(
                source,
                branding.current(),
                ReportLabels.forLocale(effectiveLocale),
                effectiveType,
                effectiveLocale,
                Instant.now());
        return pdfRenderer.render(templateRenderer.render(model));
    }
}
