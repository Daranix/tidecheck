package io.tidecheck.triage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.Finding;
import io.tidecheck.mapper.EntityMapperImpl;
import io.tidecheck.scan.FindingService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TriageServiceTest {

    private FindingService findingService;
    private TriageService service;

    @BeforeEach
    void setUp() {
        findingService = mock(FindingService.class);
        service = new TriageService(findingService, new EntityMapperImpl());
    }

    @Test
    void searchMapsDomainFindingsToViews() {
        Finding finding = new Finding();
        finding.id = 7L;
        finding.scanJobId = 3L;
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2026-0001";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.1";
        finding.detail = "example";
        finding.status = Finding.Status.OPEN;
        finding.createdAt = Instant.parse("2026-11-18T10:00:00Z");
        when(findingService.search(
                eq(Finding.Severity.HIGH), eq(Finding.Status.OPEN), eq(2L)))
                .thenReturn(List.of(finding));

        List<TriageService.FindingView> views = service.search(
                Finding.Severity.HIGH, Finding.Status.OPEN, 2L);

        assertEquals(1, views.size());
        TriageService.FindingView view = views.get(0);
        assertEquals(7L, view.id());
        assertEquals("CVE-2026-0001", view.vulnId());
        assertEquals(Finding.Severity.HIGH, view.severity());
        assertEquals(Finding.Status.OPEN, view.status());
    }

    @Test
    void searchForwardsUnfilteredCriteria() {
        when(findingService.search(isNull(), isNull(), isNull())).thenReturn(List.of());

        assertTrue(service.search(null, null, null).isEmpty());
        verify(findingService).search(null, null, null);
    }

    @Test
    void setStatusDelegatesAndReturnsFalseWhenMissing() {
        when(findingService.updateStatus(eq(9L), eq(Finding.Status.IGNORED))).thenReturn(true);
        when(findingService.updateStatus(eq(10L), eq(Finding.Status.IGNORED))).thenReturn(false);

        assertTrue(service.setStatus(9L, Finding.Status.IGNORED));
        assertFalse(service.setStatus(10L, Finding.Status.IGNORED));
        verify(findingService).updateStatus(9L, Finding.Status.IGNORED);
        verify(findingService).updateStatus(10L, Finding.Status.IGNORED);
    }
}
