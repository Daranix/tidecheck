package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.datasource.SqliteBusyRetry;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The findings writer owns the retry boundary: every attempt must be a fresh persistence
 * transaction, so a busy failure is retried instead of losing the batch.
 */
class FindingsWriterTest {

    private static final UUID JOB_ID = UUID.randomUUID();
    private static final List<NormalizedFinding> FINDINGS = List.of(
            new NormalizedFinding("trivy", "CVE-1", Severity.HIGH, "openssl", "1.0", null, "issue"));

    private FindingService findingService;
    private FindingsWriter writer;

    @BeforeEach
    void setUp() {
        findingService = mock(FindingService.class);
        writer = new FindingsWriter(findingService, new SqliteBusyRetry(
                3, Duration.ofMillis(1), Duration.ofMillis(1), millis -> {
                }));
    }

    @Test
    void retriesWhenTheDatabaseIsBusyThenSucceeds() {
        doThrow(busy()).doNothing().when(findingService).persist(eq(JOB_ID), anyList());

        writer.persist(JOB_ID, FINDINGS);

        verify(findingService, times(2)).persist(eq(JOB_ID), eq(FINDINGS));
    }

    @Test
    void doesNotRetryANonBusyFailure() {
        IllegalStateException failure = new IllegalStateException("constraint violation");
        doThrow(failure).when(findingService).persist(eq(JOB_ID), anyList());

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> writer.persist(JOB_ID, FINDINGS));

        assertSame(failure, thrown);
        verify(findingService, times(1)).persist(eq(JOB_ID), anyList());
    }

    @Test
    void givesUpAfterTheConfiguredAttemptsAndKeepsTheBusyCause() {
        doThrow(busy()).when(findingService).persist(eq(JOB_ID), anyList());

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> writer.persist(JOB_ID, FINDINGS));

        assertEquals(true, SqliteBusyRetry.isBusy(thrown), String.valueOf(thrown.getMessage()));
        verify(findingService, times(3)).persist(eq(JOB_ID), anyList());
    }

    private static RuntimeException busy() {
        return new RuntimeException(
                "could not execute statement",
                new SQLException("[SQLITE_BUSY] The database file is locked", null, 5));
    }
}
