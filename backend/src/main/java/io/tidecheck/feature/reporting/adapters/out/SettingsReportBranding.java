package io.tidecheck.feature.reporting.adapters.out;

import io.tidecheck.feature.reporting.domain.Branding;
import io.tidecheck.feature.reporting.ports.out.ReportBrandingPort;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.BrandingSettingsView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.RequiredArgsConstructor;

/** Driven adapter: projects the operator-configured settings into the reporting brand model. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class SettingsReportBranding implements ReportBrandingPort {

    private final SettingsService settings;

    @Override
    public Branding current() {
        BrandingSettingsView view = settings.branding();
        return new Branding(view.companyName(), view.logo(), view.footerNote(), view.accentColor());
    }
}
