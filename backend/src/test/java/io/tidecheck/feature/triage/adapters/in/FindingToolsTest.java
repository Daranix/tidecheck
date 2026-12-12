package io.tidecheck.feature.triage.adapters.in;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.quarkiverse.mcp.server.ToolResponse;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.mcp.application.McpIdentityRegistry;
import io.tidecheck.feature.mcp.application.McpToolSupport;
import io.tidecheck.feature.triage.application.TriageUseCase;
import io.tidecheck.feature.triage.domain.FindingDescriptionSource;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingExport;
import io.tidecheck.feature.triage.domain.FindingQuery;
import io.tidecheck.feature.triage.domain.FindingView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingToolsTest {

    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");
    private static final UUID FINDING_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SCAN_JOB_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static FindingView view(Finding.Severity severity, String vulnId, Instant createdAt) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", vulnId, severity,
                "openssl", "3.0.1", null, "detail", List.of(), false, null, createdAt);
    }

    private static FindingView detailedView() {
        return new FindingView(
                FINDING_ID, SCAN_JOB_ID, "trivy", "CVE-2026-0001", Finding.Severity.HIGH,
                "openssl", "3.0.1", null, "trivy text",
                List.of(
                        new FindingDescriptionSource("grype", "grype text"),
                        new FindingDescriptionSource("trivy", "trivy text")),
                false, null, NOW);
    }

    private static List<FindingView> fixture() {
        return List.of(
                view(Finding.Severity.MEDIUM, "CVE-1", NOW),
                view(Finding.Severity.CRITICAL, "CVE-2", NOW),
                view(Finding.Severity.HIGH, "CVE-3", NOW),
                view(Finding.Severity.HIGH, "CVE-4", NOW));
    }

    @SuppressWarnings("unchecked")
    private static List<FindingView> findings(Map<String, Object> result) {
        return (List<FindingView>) result.get("findings");
    }

    /** Exposes the injected collaborators so the tool method can be exercised without a CDI container. */
    private static final class TestableFindingTools extends FindingTools {
        TestableFindingTools(TriageUseCase triage) {
            this.triage = triage;
            this.support = new McpToolSupport(mock(McpIdentityRegistry.class));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(ToolResponse response) {
        return (Map<String, Object>) response.structuredContent();
    }

    @Test
    void summaryKeepsTheDeclaredTotalWhilePaging() {
        Map<String, Object> result = FindingTools.summarize(
                fixture(), FindingQuery.none(), 0, 2);

        assertEquals(4, result.get("total"));
        assertEquals(2, result.get("returned"));
        assertEquals(0, result.get("offset"));
        assertEquals(2, result.get("limit"));
        assertEquals(2, findings(result).size());
    }

    @Test
    void secondPageIsDisjointFromTheFirstAndKeepsTheTotal() {
        List<FindingView> all = fixture();

        Map<String, Object> first = FindingTools.summarize(all, FindingQuery.none(), 0, 2);
        Map<String, Object> second = FindingTools.summarize(all, FindingQuery.none(), 2, 2);

        assertEquals(4, second.get("total"));
        assertTrue(findings(first).stream().noneMatch(findings(second)::contains));
    }

    @Test
    void bySeverityCountsTheWholeFilteredSetNotJustThePage() {
        Map<String, Object> result = FindingTools.summarize(
                fixture(), new FindingQuery(Set.of(Finding.Severity.HIGH), null, null, null, null), 0, 1);

        assertEquals(2, result.get("total"));
        assertEquals(1, findings(result).size());
        @SuppressWarnings("unchecked")
        Map<String, Long> bySeverity = (Map<String, Long>) result.get("bySeverity");
        assertEquals(Map.of("HIGH", 2L), bySeverity);
    }

    @Test
    void orderingBySeverityThenIdIsPreserved() {
        List<FindingView> all = fixture();

        Map<String, Object> result = FindingTools.summarize(all, FindingQuery.none(), 0, 10);

        assertEquals(
                List.of(Finding.Severity.CRITICAL, Finding.Severity.HIGH,
                        Finding.Severity.HIGH, Finding.Severity.MEDIUM),
                findings(result).stream().map(FindingView::severity).toList());
    }

    @Test
    void detailExposesTheFindingAndItsSourcesWithoutUnavailableEnrichment() {
        Map<String, Object> result = FindingTools.detail(FindingDetail.of(detailedView()));

        assertEquals(FINDING_ID, result.get("findingId"));
        assertEquals(SCAN_JOB_ID, result.get("scanJobId"));
        assertEquals("CVE-2026-0001", result.get("vulnId"));
        assertEquals("trivy text", result.get("detail"));
        assertEquals(2, ((List<?>) result.get("sources")).size());
        assertFalse(result.containsKey("cvss"));
        assertFalse(result.containsKey("epss"));
        assertFalse(result.containsKey("kev"));
        assertFalse(result.containsKey("fixedVersion"));
    }

    @Test
    void detailIncludesEnrichmentWhenItIsAvailable() {
        FindingDetail detail = new FindingDetail(detailedView(), 9.8, 0.42, true, "3.0.2");

        Map<String, Object> result = FindingTools.detail(detail);

        assertEquals(9.8, result.get("cvss"));
        assertEquals(0.42, result.get("epss"));
        assertEquals(true, result.get("kev"));
        assertEquals("3.0.2", result.get("fixedVersion"));
    }

    @Test
    void detailExposesTheFixedVersionTheFindingCarries() {
        FindingView view = new FindingView(
                FINDING_ID, SCAN_JOB_ID, "trivy", "CVE-2026-0001", Finding.Severity.HIGH,
                "openssl", "3.0.1", "3.0.2", "text", List.of(), false, null, NOW);

        Map<String, Object> result = FindingTools.detail(FindingDetail.of(view));

        assertEquals("3.0.2", result.get("fixedVersion"));
    }

    @Test
    void summarizeAppliesHasFix() {
        List<FindingView> all = List.of(
                new FindingView(UUID.randomUUID(), UUID.randomUUID(), "trivy", "CVE-1",
                        Finding.Severity.HIGH, "openssl", "1.0", "1.0.2", "text", List.of(),
                        false, null, NOW),
                new FindingView(UUID.randomUUID(), UUID.randomUUID(), "trivy", "CVE-2",
                        Finding.Severity.HIGH, "openssl", "1.0", null, "text", List.of(),
                        false, null, NOW));

        Map<String, Object> result = FindingTools.summarize(
                all, new FindingQuery(Set.of(), null, null, null, true), 0, 10);

        assertEquals(1, result.get("total"));
        assertEquals("CVE-1", findings(result).getFirst().vulnId());
    }

    @Test
    void getFindingDetailReturnsTheDetailForAKnownId() {
        TriageUseCase triage = mock(TriageUseCase.class);
        when(triage.findDetail(FINDING_ID)).thenReturn(Optional.of(FindingDetail.of(detailedView())));

        ToolResponse response = new TestableFindingTools(triage)
                .getFindingDetail(FINDING_ID.toString(), null);

        assertFalse(response.isError());
        assertEquals(FINDING_ID, structured(response).get("findingId"));
    }

    @Test
    void getFindingDetailReportsAnUnknownId() {
        TriageUseCase triage = mock(TriageUseCase.class);
        when(triage.findDetail(FINDING_ID)).thenReturn(Optional.empty());

        ToolResponse response = new TestableFindingTools(triage)
                .getFindingDetail(FINDING_ID.toString(), null);

        assertTrue(response.isError());
        assertTrue(structured(response).get("error").toString().contains("Finding not found"));
    }

    @Test
    void getFindingDetailRequiresAnId() {
        ToolResponse response = new TestableFindingTools(mock(TriageUseCase.class))
                .getFindingDetail(" ", null);

        assertTrue(response.isError());
        assertEquals("findingId is required", structured(response).get("error"));
    }

    @Test
    void exportPayloadCarriesTheFormatMediaTypeTotalAndDocument() {
        Map<String, Object> result =
                FindingTools.exportPayload(FindingExport.Format.CSV, fixture());

        assertEquals("csv", result.get("format"));
        assertEquals("text/csv", result.get("mediaType"));
        assertEquals(4, result.get("total"));
        assertTrue(((String) result.get("document")).startsWith("id,scanJobId,scanner"));
    }

    @Test
    void getTriageHistoryReturnsCurrentStateAndDeclaresMissingHistory() {
        TriageUseCase triage = mock(TriageUseCase.class);
        when(triage.findDetail(FINDING_ID)).thenReturn(Optional.of(FindingDetail.of(
                new FindingView(FINDING_ID, SCAN_JOB_ID, "trivy", "CVE-2026-0001",
                        Finding.Severity.HIGH, "openssl", "3.0.1", null, "text", List.of(),
                        true, "accepted risk", NOW))));

        ToolResponse response = new TestableFindingTools(triage)
                .getTriageHistory(FINDING_ID.toString(), null);

        assertFalse(response.isError());
        Map<String, Object> result = structured(response);
        assertEquals(FINDING_ID, result.get("findingId"));
        assertEquals(true, result.get("ignored"));
        assertEquals("accepted risk", result.get("note"));
        assertEquals(false, result.get("historyAvailable"));
        assertEquals(List.of(), result.get("transitions"));
        assertEquals(List.of(), result.get("notes"));
        assertTrue(result.get("reason").toString().contains("No triage history is persisted"));
    }

    @Test
    void getTriageHistoryReportsAnUnknownId() {
        TriageUseCase triage = mock(TriageUseCase.class);
        when(triage.findDetail(FINDING_ID)).thenReturn(Optional.empty());

        ToolResponse response = new TestableFindingTools(triage)
                .getTriageHistory(FINDING_ID.toString(), null);

        assertTrue(response.isError());
        assertTrue(structured(response).get("error").toString().contains("Finding not found"));
    }

    @Test
    void getTriageHistoryRequiresAnId() {
        ToolResponse response = new TestableFindingTools(mock(TriageUseCase.class))
                .getTriageHistory(" ", null);

        assertTrue(response.isError());
        assertEquals("findingId is required", structured(response).get("error"));
    }
}
