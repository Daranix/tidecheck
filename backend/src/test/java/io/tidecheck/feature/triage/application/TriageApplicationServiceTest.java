package io.tidecheck.feature.triage.application;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TriageApplicationServiceTest {

    private FindingRepositoryPort findings;
    private TriageApplicationService service;

    @BeforeEach
    void setUp() {
        findings = mock(FindingRepositoryPort.class);
        service = new TriageApplicationService(findings);
    }

    @Test
    void searchDelegatesToTheOutboundPort() {
        UUID findingId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        FindingView view = new FindingView(
                findingId, UUID.randomUUID(), "trivy", "CVE-2026-0001", Finding.Severity.HIGH,
                "openssl", "3.0.1", null, "example", List.of(), false, null,
                Instant.parse("2026-11-18T10:00:00Z"));
        when(findings.search(Finding.Severity.HIGH, true, imageId, null, null, "id", "desc"))
                .thenReturn(List.of(view));

        List<FindingView> result = service.search(
                Finding.Severity.HIGH, true, imageId, null, null, "id", "desc");

        assertEquals(List.of(view), result);
    }

    @Test
    void summarizeDelegatesToTheOutboundPort() {
        UUID imageId = UUID.randomUUID();
        FindingAggregate aggregate = FindingAggregate.fromCounts(0, Map.of(), Map.of(), List.of(), 25);
        when(findings.summarize(Finding.Severity.HIGH, true, imageId, null, "openssl"))
                .thenReturn(aggregate);

        FindingAggregate result = service.summarize(
                Finding.Severity.HIGH, true, imageId, null, "openssl");

        assertEquals(aggregate, result);
    }

    @Test
    void findDetailDelegatesToTheOutboundPort() {
        UUID findingId = UUID.randomUUID();
        FindingDetail detail = FindingDetail.of(new FindingView(
                findingId, UUID.randomUUID(), "trivy", "CVE-2026-0001", Finding.Severity.HIGH,
                "openssl", "3.0.1", null, "example", List.of(), false, null,
                Instant.parse("2026-11-18T10:00:00Z")));
        when(findings.findDetail(findingId)).thenReturn(Optional.of(detail));

        assertEquals(Optional.of(detail), service.findDetail(findingId));
    }

    @Test
    void updateTriageDelegatesToTheOutboundPort() {
        UUID findingId = UUID.randomUUID();
        when(findings.updateTriage(findingId, true, "accepted risk")).thenReturn(true);

        assertTrue(service.updateTriage(findingId, true, "accepted risk"));
        verify(findings).updateTriage(findingId, true, "accepted risk");
    }
}
