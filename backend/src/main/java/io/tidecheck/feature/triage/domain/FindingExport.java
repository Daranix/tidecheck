package io.tidecheck.feature.triage.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.tidecheck.domain.Finding;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Renders the current filtered findings as an export document.
 *
 * <p>Every format is built from the existing {@link FindingView} read model, so exporting needs
 * no extra dependency or persistence: JSON is an array of findings, CSV is one row per finding,
 * SARIF is 2.1.0 and CycloneDX is a 1.5 JSON BOM.
 */
public final class FindingExport {

    public enum Format {
        JSON, CSV, SARIF, CYCLONEDX;

        /** Lower-case wire name used in the MCP payload. */
        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** One rendered export: the document text plus the metadata the MCP payload reports. */
    public record Document(Format format, String mediaType, String content, int total) {
    }

    static final String CSV_HEADER =
            "id,scanJobId,scanner,vulnId,severity,component,version,ignored,note,detail,createdAt";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private FindingExport() {
    }

    /** Parses a wire format name, case-insensitively; an unknown value is rejected with the options. */
    public static Format parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "format is required: json, csv, sarif, cyclonedx");
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "json" -> Format.JSON;
            case "csv" -> Format.CSV;
            case "sarif" -> Format.SARIF;
            case "cyclonedx" -> Format.CYCLONEDX;
            default -> throw new IllegalArgumentException(
                    "Unknown format: " + value + " (supported: json, csv, sarif, cyclonedx)");
        };
    }

    /** Renders one document for the already-filtered findings. */
    public static Document render(Format format, List<FindingView> findings) {
        List<FindingView> items = findings == null ? List.of() : List.copyOf(findings);
        return switch (format) {
            case JSON -> new Document(format, "application/json", json(items), items.size());
            case CSV -> new Document(format, "text/csv", csv(items), items.size());
            case SARIF -> new Document(format, "application/sarif+json", sarif(items), items.size());
            case CYCLONEDX -> new Document(
                    format, "application/vnd.cyclonedx+json", cyclonedx(items), items.size());
        };
    }

    private static String json(List<FindingView> items) {
        ArrayNode array = MAPPER.createArrayNode();
        for (FindingView view : items) {
            ObjectNode node = array.addObject();
            node.put("id", view.id().toString());
            putIfPresent(node, "scanJobId", view.scanJobId() == null ? null : view.scanJobId().toString());
            putIfPresent(node, "scanner", view.scanner());
            putIfPresent(node, "vulnId", view.vulnId());
            node.put("severity", severityName(view.severity()));
            putIfPresent(node, "component", view.component());
            putIfPresent(node, "version", view.version());
            putIfPresent(node, "detail", view.detail());
            node.put("ignored", view.ignored());
            putIfPresent(node, "note", view.note());
            putIfPresent(node, "createdAt", view.createdAt() == null ? null : view.createdAt().toString());
            ArrayNode sources = node.putArray("sources");
            for (FindingDescriptionSource source : view.sources()) {
                ObjectNode entry = sources.addObject();
                putIfPresent(entry, "scanner", source.scanner());
                putIfPresent(entry, "description", source.description());
            }
        }
        return write(array);
    }

    private static String csv(List<FindingView> items) {
        StringBuilder out = new StringBuilder(CSV_HEADER).append("\r\n");
        for (FindingView view : items) {
            String[] cells = {
                text(view.id()),
                text(view.scanJobId()),
                view.scanner(),
                view.vulnId(),
                severityName(view.severity()),
                view.component(),
                view.version(),
                Boolean.toString(view.ignored()),
                view.note(),
                view.detail(),
                text(view.createdAt())
            };
            out.append(Arrays.stream(cells)
                    .map(FindingExport::csvCell)
                    .collect(Collectors.joining(","))).append("\r\n");
        }
        return out.toString();
    }

    private static String csvCell(String value) {
        if (value == null) {
            return "";
        }
        boolean quote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        String escaped = value.replace("\"", "\"\"");
        return quote ? "\"" + escaped + "\"" : escaped;
    }

    private static String sarif(List<FindingView> items) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("$schema", "https://json.schemastore.org/sarif-2.1.0.json");
        root.put("version", "2.1.0");
        ObjectNode run = root.putArray("runs").addObject();
        ObjectNode driver = run.putObject("tool").putObject("driver");
        driver.put("name", "Tidecheck");
        ArrayNode rules = driver.putArray("rules");
        Map<String, ObjectNode> rulesById = new LinkedHashMap<>();
        for (FindingView view : items) {
            String ruleId = view.vulnId() == null ? "unknown" : view.vulnId();
            rulesById.computeIfAbsent(ruleId, id -> {
                ObjectNode rule = MAPPER.createObjectNode();
                rule.put("id", id);
                return rule;
            });
        }
        rulesById.values().forEach(rules::add);

        ArrayNode results = run.putArray("results");
        for (FindingView view : items) {
            ObjectNode result = results.addObject();
            result.put("ruleId", view.vulnId() == null ? "unknown" : view.vulnId());
            result.put("level", sarifLevel(view.severity()));
            result.putObject("message").put("text", message(view));
            result.putObject("partialFingerprints")
                    .put("tidecheckFindingId/v1", view.id().toString());
            ObjectNode artifact = result.putArray("locations")
                    .addObject()
                    .putObject("physicalLocation")
                    .putObject("artifactLocation");
            artifact.put("uri", view.component() == null ? "" : view.component());
        }
        return write(root);
    }

    private static String cyclonedx(List<FindingView> items) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("bomFormat", "CycloneDX");
        root.put("specVersion", "1.5");
        root.put("version", 1);
        ObjectNode tool = root.putObject("metadata")
                .putObject("tools")
                .putArray("components")
                .addObject();
        tool.put("type", "application");
        tool.put("name", "Tidecheck");

        Map<String, ObjectNode> componentsByRef = new LinkedHashMap<>();
        for (FindingView view : items) {
            String ref = bomRef(view);
            componentsByRef.computeIfAbsent(ref, key -> {
                ObjectNode component = MAPPER.createObjectNode();
                component.put("type", "library");
                component.put("bom-ref", key);
                component.put("name", view.component() == null ? "unknown" : view.component());
                putIfPresent(component, "version", view.version());
                return component;
            });
        }
        ArrayNode components = root.putArray("components");
        componentsByRef.values().forEach(components::add);

        ArrayNode vulnerabilities = root.putArray("vulnerabilities");
        for (FindingView view : items) {
            ObjectNode vulnerability = vulnerabilities.addObject();
            vulnerability.put("bom-ref", view.id().toString());
            vulnerability.put("id", view.vulnId() == null ? "unknown" : view.vulnId());
            vulnerability.putObject("source")
                    .put("name", view.scanner() == null ? "unknown" : view.scanner());
            ObjectNode rating = vulnerability.putArray("ratings").addObject();
            rating.put("severity", cyclonedxSeverity(view.severity()));
            rating.put("method", "other");
            vulnerability.putArray("affects").addObject().put("ref", bomRef(view));
            if (view.ignored()) {
                ObjectNode analysis = vulnerability.putObject("analysis");
                analysis.put("state", "not_affected");
                if (view.note() != null && !view.note().isBlank()) {
                    analysis.put("detail", view.note());
                }
            }
        }
        return write(root);
    }

    private static String bomRef(FindingView view) {
        String component = view.component() == null ? "unknown" : view.component();
        return "component:" + component + "@" + (view.version() == null ? "" : view.version());
    }

    private static String message(FindingView view) {
        if (view.detail() != null && !view.detail().isBlank()) {
            return view.detail();
        }
        return view.vulnId() == null ? view.id().toString() : view.vulnId();
    }

    private static String sarifLevel(Finding.Severity severity) {
        if (severity == null) {
            return "none";
        }
        return switch (severity) {
            case CRITICAL, HIGH -> "error";
            case MEDIUM -> "warning";
            case LOW, INFO -> "note";
            case UNKNOWN -> "none";
        };
    }

    private static String cyclonedxSeverity(Finding.Severity severity) {
        return severity == null ? "unknown" : severity.name().toLowerCase(Locale.ROOT);
    }

    private static String severityName(Finding.Severity severity) {
        return severity == null ? "UNKNOWN" : severity.name();
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static void putIfPresent(ObjectNode node, String key, String value) {
        if (value != null) {
            node.put(key, value);
        }
    }

    private static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot render the findings export", exception);
        }
    }
}
