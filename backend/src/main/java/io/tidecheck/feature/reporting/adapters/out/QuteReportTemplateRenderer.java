package io.tidecheck.feature.reporting.adapters.out;

import io.quarkus.qute.Engine;
import io.quarkus.qute.RawString;
import io.quarkus.qute.Template;
import io.tidecheck.feature.reporting.domain.ReportModel;
import io.tidecheck.feature.reporting.ports.out.ReportTemplateRenderer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;

/**
 * Driven adapter: renders the HTML template with Qute.
 *
 * <p>The stylesheet is a separate static resource injected raw: Qute treats every brace as an
 * expression, so CSS cannot live inside the template. The accent color is the only dynamic value
 * and it is validated as a hex color at the settings boundary.
 */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class QuteReportTemplateRenderer implements ReportTemplateRenderer {

    static final String TEMPLATE_RESOURCE = "templates/reports/report.html";
    static final String STYLESHEET_RESOURCE = "templates/reports/report.css";
    static final String ACCENT_TOKEN = "__ACCENT__";

    private final Engine engine;
    private volatile Template template;

    @Override
    public String render(ReportModel model) {
        String css = readResource(STYLESHEET_RESOURCE)
                .replace(ACCENT_TOKEN, model.branding().accentColor());
        return template()
                .data("report", model)
                .data("css", new RawString(css))
                .render();
    }

    private Template template() {
        Template current = template;
        if (current == null) {
            current = engine.parse(readResource(TEMPLATE_RESOURCE));
            template = current;
        }
        return current;
    }

    static String readResource(String path) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try (InputStream stream = loader.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Report resource not found on the classpath: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read report resource: " + path, exception);
        }
    }
}
