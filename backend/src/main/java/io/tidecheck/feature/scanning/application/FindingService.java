package io.tidecheck.feature.scanning.application;

import io.tidecheck.feature.scanning.domain.ScanFindingPage;
import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.VulnerabilityDescription;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class FindingService {

    private final EntityManager entityManager;

    @Transactional
    public void persist(UUID jobId, List<NormalizedFinding> findings) {
        for (NormalizedFinding item : findings) {
            ensureDescription(item.scanner(), item.vulnId(), item.detail());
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
            finding.fixedVersion = item.fixedVersion();
            finding.persist();
        }
    }

    /**
     * Creates the catalog row for a scanner/vulnerability pair, or fills a still missing text.
     * A stored description is never overwritten, so the report stays stable across scans.
     */
    private void ensureDescription(String scanner, String vulnId, String detail) {
        VulnerabilityDescription existing = VulnerabilityDescription
                .<VulnerabilityDescription>find("vulnId = ?1 and scanner = ?2", vulnId, scanner)
                .firstResult();
        if (existing == null) {
            VulnerabilityDescription created = new VulnerabilityDescription();
            created.vulnId = vulnId;
            created.scanner = scanner;
            created.description = detail;
            created.persist();
        } else if (existing.description == null && detail != null && !detail.isBlank()) {
            existing.description = detail;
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
        return list(severity, ignored, imageId, null, null, null, null);
    }

    public List<Finding> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            String sortBy,
            String sortDir) {
        return list(severity, ignored, imageId, null, null, sortBy, sortDir);
    }

    public List<Finding> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q,
            String sortBy,
            String sortDir) {
        return list(severity, ignored, imageId, scanJobId, q, sortBy, sortDir);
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
        QueryParts parts = where(severity, ignored, imageId, scanJobId, q);
        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(f) from Finding f where " + parts.where(), Long.class);
        apply(countQuery, parts.parameters());
        long totalItems = countQuery.getSingleResult();

        TypedQuery<Finding> resultQuery = entityManager.createQuery(
                "select f from Finding f where " + parts.where() + orderBy(sortBy, sortDir),
                Finding.class);
        apply(resultQuery, parts.parameters());
        int resolvedSize = Math.max(1, size);
        List<Finding> items = resultQuery
                .setFirstResult(Math.max(0, page - 1) * resolvedSize)
                .setMaxResults(resolvedSize)
                .getResultList();
        return new ScanFindingPage(items, totalItems);
    }

    private List<Finding> list(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q,
            String sortBy,
            String sortDir) {
        QueryParts parts = where(severity, ignored, imageId, scanJobId, q);
        TypedQuery<Finding> query = entityManager.createQuery(
                "select f from Finding f where " + parts.where() + orderBy(sortBy, sortDir),
                Finding.class);
        apply(query, parts.parameters());
        return query.getResultList();
    }

    private static QueryParts where(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String q) {
        StringBuilder where = new StringBuilder("1=1");
        Map<String, Object> parameters = new LinkedHashMap<>();
        if (severity != null) {
            where.append(" and f.severity = :severity");
            parameters.put("severity", severity);
        }
        if (ignored != null) {
            where.append(" and f.ignored = :ignored");
            parameters.put("ignored", ignored);
        }
        if (imageId != null) {
            where.append(" and f.scanJobId in (select j.id from ScanJob j where j.imageId = :imageId)");
            parameters.put("imageId", imageId);
        }
        if (scanJobId != null) {
            where.append(" and f.scanJobId = :scanJobId");
            parameters.put("scanJobId", scanJobId);
        }
        if (q != null && !q.isBlank()) {
            where.append(" and (lower(f.vulnId) like :query or lower(f.component) like :query")
                    .append(" or exists (select 1 from VulnerabilityDescription d")
                    .append(" where d.vulnId = f.vulnId and d.scanner = f.scanner")
                    .append(" and lower(d.description) like :query))");
            parameters.put("query", "%" + q.trim().toLowerCase(Locale.ROOT) + "%");
        }
        return new QueryParts(where.toString(), parameters);
    }

    private static String orderBy(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "vulnerability", "vulnId" -> "vulnId";
            case "severity" -> "severity";
            case "component" -> "component";
            case "scanner" -> "scanner";
            case "ignored" -> "ignored";
            case "created" -> "createdAt";
            default -> "id";
        };
        return " order by f." + field + ("asc".equalsIgnoreCase(sortDir) ? " asc" : " desc");
    }

    private static void apply(TypedQuery<?> query, Map<String, Object> parameters) {
        parameters.forEach(query::setParameter);
    }

    private record QueryParts(String where, Map<String, Object> parameters) {
    }
}
