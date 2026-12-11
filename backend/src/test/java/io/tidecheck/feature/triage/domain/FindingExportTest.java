package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingExportTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");
    private static final UUID FINDING_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SCAN_JOB_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static FindingView view(Finding.Severity severity, String vulnId, String component,
            String detail, boolean ignored, String note) {
        return new FindingView(
                FINDING_ID, SCAN_JOB_ID, "trivy", vulnId, severity, component,
                "3.0.1", null, detail, List.of(new FindingDescriptionSource("trivy", detail)),
                ignored, note, NOW);
    }

    private static List<FindingView> fixture() {
        return List.of(
                view(Finding.Severity.CRITICAL, "CVE-1", "openssl", "critical text", false, null),
                view(Finding.Severity.LOW, "CVE-2", "zlib", "low text", true, "accepted risk"));
    }

    private static JsonNode json(FindingExport.Document document) throws Exception {
        return MAPPER.readTree(document.content());
    }

    @Test
    void jsonExportIsAnArrayWithOneEntryPerFinding() throws Exception {
        FindingExport.Document document =
                FindingExport.render(FindingExport.Format.JSON, fixture());

        JsonNode root = json(document);
        assertEquals(2, root.size());
        assertEquals(2, document.total());
        assertEquals("application/json", document.mediaType());
        assertEquals("CVE-1", root.get(0).get("vulnId").asText());
        assertEquals("CRITICAL", root.get(0).get("severity").asText());
        assertEquals(NOW.toString(), root.get(0).get("createdAt").asText());
        assertTrue(root.get(1).get("ignored").asBoolean());
        assertEquals("accepted risk", root.get(1).get("note").asText());
    }

    @Test
    void csvExportHasAHeaderAndOneEscapedRowPerFinding() {
        FindingView tricky = view(
                Finding.Severity.HIGH, "CVE-3", "lib,quoted", "line one\nline \"two\"", false, null);

        FindingExport.Document document =
                FindingExport.render(FindingExport.Format.CSV, List.of(tricky));

        String[] lines = document.content().split("\r\n");
        assertEquals(
                "id,scanJobId,scanner,vulnId,severity,component,version,ignored,note,detail,createdAt",
                lines[0]);
        assertEquals(2, lines.length);
        assertTrue(lines[1].contains("\"lib,quoted\""));
        assertTrue(lines[1].contains("\"line one\nline \"\"two\"\"\""));
        assertEquals("text/csv", document.mediaType());
    }

    @Test
    void sarifExportIsAValidDocumentWithMappedLevels() throws Exception {
        FindingExport.Document document =
                FindingExport.render(FindingExport.Format.SARIF, fixture());

        JsonNode root = json(document);
        assertEquals("2.1.0", root.get("version").asText());
        JsonNode results = root.get("runs").get(0).get("results");
        assertEquals(2, results.size());
        assertEquals("CVE-1", results.get(0).get("ruleId").asText());
        assertEquals("error", results.get(0).get("level").asText());
        assertEquals("note", results.get(1).get("level").asText());
        assertEquals("critical text", results.get(0).get("message").get("text").asText());
        assertEquals("application/sarif+json", document.mediaType());
    }

    @Test
    void cyclonedxExportIsAValidBom() throws Exception {
        FindingExport.Document document =
                FindingExport.render(FindingExport.Format.CYCLONEDX, fixture());

        JsonNode root = json(document);
        assertEquals("CycloneDX", root.get("bomFormat").asText());
        assertEquals("1.5", root.get("specVersion").asText());
        assertEquals(2, root.get("components").size());
        JsonNode vulnerabilities = root.get("vulnerabilities");
        assertEquals(2, vulnerabilities.size());
        assertEquals("CVE-1", vulnerabilities.get(0).get("id").asText());
        assertEquals("critical", vulnerabilities.get(0).get("ratings").get(0).get("severity").asText());
        assertEquals("not_affected",
                vulnerabilities.get(1).get("analysis").get("state").asText());
    }

    @Test
    void emptyExportIsStillAValidDocument() throws Exception {
        assertEquals("[]", FindingExport.render(FindingExport.Format.JSON, List.of()).content());

        JsonNode sarif = json(FindingExport.render(FindingExport.Format.SARIF, List.of()));
        assertEquals(0, sarif.get("runs").get(0).get("results").size());

        JsonNode bom = json(FindingExport.render(FindingExport.Format.CYCLONEDX, List.of()));
        assertEquals(0, bom.get("vulnerabilities").size());
    }

    @Test
    void formatParsingIsCaseInsensitiveAndRejectsUnknownValues() {
        assertEquals(FindingExport.Format.SARIF, FindingExport.parse("SARIF"));
        assertEquals(FindingExport.Format.CYCLONEDX, FindingExport.parse("cyclonedx"));
        assertEquals(FindingExport.Format.CSV, FindingExport.parse(" csv "));
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> FindingExport.parse("xml"));
        assertTrue(error.getMessage().contains("json, csv, sarif, cyclonedx"));
    }
}
