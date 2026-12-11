package io.tidecheck.feature.scanning.application;

import io.tidecheck.datasource.SqliteBusyRetry;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;

/**
 * Persists a scan's findings, retrying SQLite contention with bounded backoff.
 *
 * <p>{@link FindingService#persist} is transactional, so each attempt must run in its own
 * transaction: this bean is deliberately non-transactional and the retry wraps the call, never
 * the inside of a rolled-back transaction.
 */
@ApplicationScoped
public class FindingsWriter {

    private final FindingService findingService;
    private final SqliteBusyRetry retry;

    @Inject
    public FindingsWriter(FindingService findingService, SqliteBusyRetry retry) {
        this.findingService = findingService;
        this.retry = retry;
    }

    public void persist(UUID jobId, List<NormalizedFinding> findings) {
        retry.call(() -> {
            findingService.persist(jobId, findings);
            return null;
        });
    }
}
