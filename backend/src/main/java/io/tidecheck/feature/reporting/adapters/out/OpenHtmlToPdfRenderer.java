package io.tidecheck.feature.reporting.adapters.out;

import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import io.tidecheck.feature.reporting.ports.out.ReportPdfRenderer;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;

/**
 * Driven adapter over OpenHTMLtoPDF: a pure-Java HTML/CSS renderer, no browser process involved.
 *
 * <p>The engine is a print-oriented subset of CSS (no flexbox, grid or JavaScript), so the
 * template is written with tables and blocks. Jsoup normalizes the HTML before rendering.
 */
@ApplicationScoped
public class OpenHtmlToPdfRenderer implements ReportPdfRenderer {

    @Override
    public byte[] render(String html) {
        if (html == null || html.isBlank()) {
            throw new IllegalArgumentException("html is required");
        }
        // OpenHTMLtoPDF consumes XHTML: Jsoup normalizes the markup and emits well-formed XML
        // (self-closed void elements, escaped entities) without the lowercase HTML doctype.
        Document document = Jsoup.parse(html);
        document.outputSettings()
                .syntax(Document.OutputSettings.Syntax.xml)
                .escapeMode(Entities.EscapeMode.xhtml);
        String normalized = document.html();
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useSVGDrawer(new BatikSVGDrawer());
            builder.withHtmlContent(normalized, null);
            builder.toStream(output);
            builder.run();
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to render the report PDF", exception);
        }
    }
}
