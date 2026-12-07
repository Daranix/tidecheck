package io.tidecheck.feature.triage.application;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.Finding;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import java.time.Instant;
import java.util.List;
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
                "openssl", "3.0.1", "example", Finding.Status.OPEN, Instant.parse("2026-11-18T10:00:00Z"));
        when(findings.search(Finding.Severity.HIGH, Finding.Status.OPEN, imageId, null, null, "id", "desc"))
                .thenReturn(List.of(view));

        List<FindingView> result = service.search(
                Finding.Severity.HIGH, Finding.Status.OPEN, imageId, null, null, "id", "desc");

        assertEquals(List.of(view), result);
    }

    @Test
    void setStatusDelegatesToTheOutboundPort() {
        UUID findingId = UUID.randomUUID();
        when(findings.updateStatus(findingId, Finding.Status.IGNORED)).thenReturn(true);

        assertTrue(service.setStatus(findingId, Finding.Status.IGNORED));
        verify(findings).updateStatus(findingId, Finding.Status.IGNORED);
    }
}
