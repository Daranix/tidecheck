package io.tidecheck.feature.scanning.application;

import io.tidecheck.feature.scanning.domain.ScanFindingPage;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.tidecheck.domain.Finding;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class FindingService {

    @Transactional
    public void persist(UUID jobId, List<NormalizedFinding> findings) {
        for (NormalizedFinding item : findings) {
            if (Finding.count("scanJobId = ?1 and scanner = ?2 and vulnId = ?3 and component = ?4",
                    jobId, item.scanner(), item.vulnId(), item.component()) > 0) {
                continue;
            }
            Finding finding = new Finding();
            finding.scanJobId = jobId;
            finding.scanner = item.scanner();
            finding.vulnId = item.vulnId();
            finding.severity = Finding.Severity.valueOf(item.severity().name());
            finding.component = item.component();
            finding.version = item.version();
            finding.detail = item.detail();
            finding.persist();
        }
    }

    @Transactional
    public boolean updateTriage(UUID findingId, Boolean ignored, String note) {
        Finding finding = Finding.findById(findingId);
        if (finding == null) {
            return false;
        }
        if (ignored != null) {
            finding.ignored = ignored;
        }
        if (note != null) {
            String normalized = note.trim();
            finding.note = normalized.isEmpty() ? null : normalized;
        }
        finding.updatedAt = Instant.now();
        return true;
    }

    public List<Finding> search(Finding.Severity severity, Boolean ignored, UUID imageId) {
        return query(severity, ignored, imageId, null, null, null, null).list();
    }

    public List<Finding> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            String sortBy,
            String sortDir) {
        return query(severity, ignored, imageId, null, null, sortBy, sortDir).list();
    }

    public List<Finding> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q,
            String sortBy,
            String sortDir) {
        return query(severity, ignored, imageId, scanJobId, q, sortBy, sortDir).list();
    }

    /** Filters, sorts and pages in the database; the caller never materializes the full table. */
    public ScanFindingPage searchPage(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q,
            String sortBy,
            String sortDir,
            int page,
            int size) {
        PanacheQuery<Finding> query = query(severity, ignored, imageId, scanJobId, q, sortBy, sortDir);
        long totalItems = query.count();
        List<Finding> items = query.page(Page.of(Math.max(0, page - 1), Math.max(1, size))).list();
        return new ScanFindingPage(items, totalItems);
    }

    private PanacheQuery<Finding> query(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q,
            String sortBy,
            String sortDir) {
        StringBuilder where = new StringBuilder("1=1");
        List<Object> parameters = new ArrayList<>();
        if (severity != null) {
            where.append(" and severity = ?").append(parameters.size() + 1);
            parameters.add(severity);
        }
        if (ignored != null) {
            where.append(" and ignored = ?").append(parameters.size() + 1);
            parameters.add(ignored);
        }
        if (imageId != null) {
            where.append(" and scanJobId in (select id from ScanJob where imageId = ?")
                    .append(parameters.size() + 1).append(")");
            parameters.add(imageId);
        }
        if (scanJobId != null) {
            where.append(" and scanJobId = ?").append(parameters.size() + 1);
            parameters.add(scanJobId);
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + q.trim().toLowerCase() + "%";
            int paramIndex = parameters.size() + 1;
            where.append(" and (lower(vulnId) like ?").append(paramIndex)
                    .append(" or lower(component) like ?").append(paramIndex)
                    .append(" or lower(coalesce(detail, '')) like ?").append(paramIndex)
                    .append(")");
            parameters.add(pattern);
        }
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "vulnerability", "vulnId" -> "vulnId";
            case "severity" -> "severity";
            case "component" -> "component";
            case "scanner" -> "scanner";
            case "ignored" -> "ignored";
            case "created" -> "createdAt";
            default -> "id";
        };
        io.quarkus.panache.common.Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? io.quarkus.panache.common.Sort.Direction.Ascending
                : io.quarkus.panache.common.Sort.Direction.Descending;
        return Finding.find(
                where.toString(),
                io.quarkus.panache.common.Sort.by(field, direction),
                parameters.toArray());
    }
}
