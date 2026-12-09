package io.tidecheck.feature.reporting.domain;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Localized strings used by the report template.
 *
 * <p>Kept as a plain map (instead of a Qute {@code @MessageBundle}) so the template can be
 * rendered and asserted in a plain unit test without CDI. The supported languages mirror the SPA.
 */
public final class ReportLabels {

    private ReportLabels() {
    }

    public static Map<String, String> forLocale(Locale locale) {
        boolean spanish = locale != null && "es".equalsIgnoreCase(locale.getLanguage());
        return spanish ? spanish() : english();
    }

    private static Map<String, String> english() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("reportTitle", "Vulnerability report");
        labels.put("executiveTitle", "Executive report");
        labels.put("technicalTitle", "Technical report");
        labels.put("combinedTitle", "Combined report");
        labels.put("generatedOn", "Generated on");
        labels.put("scanMetadata", "Scan metadata");
        labels.put("image", "Image");
        labels.put("digest", "Digest");
        labels.put("scanJob", "Scan job");
        labels.put("status", "Status");
        labels.put("scanners", "Scanners");
        labels.put("triggeredBy", "Triggered by");
        labels.put("startedAt", "Started");
        labels.put("finishedAt", "Finished");
        labels.put("duration", "Duration");
        labels.put("executiveSummary", "Executive summary");
        labels.put("totalFindings", "Total findings");
        labels.put("findingsBySeverity", "Findings by severity");
        labels.put("severity", "Severity");
        labels.put("count", "Count");
        labels.put("severityCritical", "Critical");
        labels.put("severityHigh", "High");
        labels.put("severityMedium", "Medium");
        labels.put("severityLow", "Low");
        labels.put("severityInfo", "Info");
        labels.put("severityUnknown", "Unknown");
        labels.put("triageStatus", "Triage status");
        labels.put("triageOpen", "Open");
        labels.put("triageTriaged", "Triaged");
        labels.put("triageResolved", "Resolved");
        labels.put("triageIgnored", "Ignored");
        labels.put("topFindings", "Top findings");
        labels.put("recommendations", "Recommendations");
        labels.put("recommendationCritical", "Remediate CRITICAL and HIGH findings first; they carry the largest exposure.");
        labels.put("recommendationTriage", "Review every OPEN finding and assign an owner before the next scan.");
        labels.put("recommendationRescan", "Re-scan the image after applying fixes to confirm the findings are gone.");
        labels.put("technicalDetails", "Technical details");
        labels.put("findings", "Findings");
        labels.put("noFindings", "No findings were recorded for this scan.");
        labels.put("vulnerability", "Vulnerability");
        labels.put("packageLabel", "Package");
        labels.put("installedVersion", "Installed version");
        labels.put("scanner", "Scanner");
        labels.put("detail", "Detail");
        labels.put("appendix", "Appendix");
        labels.put("rawArtifacts", "Raw scanner artifacts");
        labels.put("rawAvailable", "The raw scanner report is stored as a scan job artifact.");
        labels.put("rawUnavailable", "No raw scanner report is stored for this scan.");
        labels.put("tableOfContents", "Table of contents");
        labels.put("notAvailable", "n/a");
        labels.put("statusOpen", "Open");
        labels.put("statusTriaged", "Triaged");
        labels.put("statusResolved", "Resolved");
        labels.put("statusIgnored", "Ignored");
        labels.put("repository", "Code repository");
        labels.put("gitUrl", "Git URL");
        labels.put("branch", "Branch");
        labels.put("commit", "Commit");
        labels.put("filesAnalyzed", "Analyzed files");
        labels.put("linesAnalyzed", "Analyzed lines");
        labels.put("codeInventory", "Analyzed inventory");
        labels.put("rule", "Rule");
        labels.put("location", "Location");
        labels.put("message", "Message");
        labels.put("snippet", "Code snippet");
        return Map.copyOf(labels);
    }

    private static Map<String, String> spanish() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("reportTitle", "Informe de vulnerabilidades");
        labels.put("executiveTitle", "Informe ejecutivo");
        labels.put("technicalTitle", "Informe técnico");
        labels.put("combinedTitle", "Informe combinado");
        labels.put("generatedOn", "Generado el");
        labels.put("scanMetadata", "Metadatos del escaneo");
        labels.put("image", "Imagen");
        labels.put("digest", "Digest");
        labels.put("scanJob", "Trabajo de escaneo");
        labels.put("status", "Estado");
        labels.put("scanners", "Escáneres");
        labels.put("triggeredBy", "Disparado por");
        labels.put("startedAt", "Inicio");
        labels.put("finishedAt", "Fin");
        labels.put("duration", "Duración");
        labels.put("executiveSummary", "Resumen ejecutivo");
        labels.put("totalFindings", "Hallazgos totales");
        labels.put("findingsBySeverity", "Hallazgos por severidad");
        labels.put("severity", "Severidad");
        labels.put("count", "Cantidad");
        labels.put("severityCritical", "Crítica");
        labels.put("severityHigh", "Alta");
        labels.put("severityMedium", "Media");
        labels.put("severityLow", "Baja");
        labels.put("severityInfo", "Informativa");
        labels.put("severityUnknown", "Desconocida");
        labels.put("triageStatus", "Estado de triaje");
        labels.put("triageOpen", "Abiertos");
        labels.put("triageTriaged", "Triados");
        labels.put("triageResolved", "Resueltos");
        labels.put("triageIgnored", "Ignorados");
        labels.put("topFindings", "Hallazgos principales");
        labels.put("recommendations", "Recomendaciones");
        labels.put("recommendationCritical", "Remediar primero los hallazgos CRÍTICOS y ALTOS; concentran la mayor exposición.");
        labels.put("recommendationTriage", "Revisar cada hallazgo ABIERTO y asignar un responsable antes del próximo escaneo.");
        labels.put("recommendationRescan", "Repetir el escaneo de la imagen tras aplicar las correcciones para confirmar que desaparecen.");
        labels.put("technicalDetails", "Detalle técnico");
        labels.put("findings", "Hallazgos");
        labels.put("noFindings", "No se registraron hallazgos en este escaneo.");
        labels.put("vulnerability", "Vulnerabilidad");
        labels.put("packageLabel", "Paquete");
        labels.put("installedVersion", "Versión instalada");
        labels.put("scanner", "Escáner");
        labels.put("detail", "Detalle");
        labels.put("appendix", "Apéndice");
        labels.put("rawArtifacts", "Artefactos crudos de los escáneres");
        labels.put("rawAvailable", "El informe crudo de los escáneres está guardado como artefacto del trabajo.");
        labels.put("rawUnavailable", "No hay informe crudo guardado para este escaneo.");
        labels.put("tableOfContents", "Índice");
        labels.put("notAvailable", "n/d");
        labels.put("statusOpen", "Abierto");
        labels.put("statusTriaged", "Triado");
        labels.put("statusResolved", "Resuelto");
        labels.put("statusIgnored", "Ignorado");
        labels.put("repository", "Repositorio de código");
        labels.put("gitUrl", "URL de Git");
        labels.put("branch", "Rama");
        labels.put("commit", "Commit");
        labels.put("filesAnalyzed", "Archivos analizados");
        labels.put("linesAnalyzed", "Líneas analizadas");
        labels.put("codeInventory", "Inventario analizado");
        labels.put("rule", "Regla");
        labels.put("location", "Ubicación");
        labels.put("message", "Mensaje");
        labels.put("snippet", "Fragmento de código");
        return Map.copyOf(labels);
    }
}
