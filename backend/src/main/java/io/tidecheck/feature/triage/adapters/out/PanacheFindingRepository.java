package io.tidecheck.feature.triage.adapters.out;

import io.tidecheck.feature.scanning.domain.ScanFindingPage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.VulnerabilityDescription;
import io.tidecheck.feature.triage.domain.FindingDescriptionSource;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.domain.FindingDetail;
import io.tidecheck.feature.triage.domain.FindingPage;
import io.tidecheck.feature.triage.domain.FindingView;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import io.tidecheck.feature.scanning.application.FindingService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

/** Driven adapter: maps the existing Panache-backed finding service to the triage port. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class PanacheFindingRepository implements FindingRepositoryPort {

    /** How many components the summary ranks; the SQL GROUP BY is bounded to the same number. */
    static final int TOP_COMPONENTS = 25;

    private final FindingService findingService;
    private final EntityManager entityManager;

    @Override
    public List<FindingView> search(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir) {
        List<Finding> items = findingService.search(
                severity, ignored, imageId, scanJobId, query, sortBy, sortDir);
        Map<String, List<FindingDescriptionSource>> descriptions = descriptions(items);
        return items.stream().map(finding -> toView(finding, descriptions)).toList();
    }

    @Override
    public FindingPage searchPage(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size) {
        ScanFindingPage result = findingService.searchPage(
                severity, ignored, imageId, scanJobId, query, sortBy, sortDir, page, size);
        Map<String, List<FindingDescriptionSource>> descriptions = descriptions(result.items());
        return new FindingPage(
                result.items().stream().map(finding -> toView(finding, descriptions)).toList(),
                result.totalItems());
    }

    @Override
    @Transactional
    public FindingAggregate summarize(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query) {
        // The summary describes the full filtered set, so every figure comes from an
        // aggregate query in the database; no finding is ever materialized in memory.
        QueryParts parts = where(severity, ignored, imageId, scanJobId, query);

        TypedQuery<Long> totalQuery = entityManager.createQuery(
                "select count(f) from Finding f where " + parts.where(), Long.class);
        apply(totalQuery, parts.parameters());
        long totalItems = totalQuery.getSingleResult();

        TypedQuery<Object[]> severityQuery = entityManager.createQuery(
                "select f.severity, count(f) from Finding f where " + parts.where()
                        + " group by f.severity",
                Object[].class);
        apply(severityQuery, parts.parameters());
        Map<Finding.Severity, Long> bySeverity = new EnumMap<>(Finding.Severity.class);
        for (Object[] row : severityQuery.getResultList()) {
            bySeverity.put(normalize((Finding.Severity) row[0]), ((Number) row[1]).longValue());
        }

        TypedQuery<Object[]> componentQuery = entityManager.createQuery(
                "select f.component, count(f) from Finding f where " + parts.where()
                        + " group by f.component order by count(f) desc, f.component asc",
                Object[].class);
        apply(componentQuery, parts.parameters());
        componentQuery.setMaxResults(TOP_COMPONENTS);
        List<String> components = new ArrayList<>();
        for (Object[] row : componentQuery.getResultList()) {
            components.add((String) row[0]);
        }

        TypedQuery<Object[]> scannerQuery = entityManager.createQuery(
                "select f.scanner, f.severity, count(f) from Finding f where " + parts.where()
                        + " group by f.scanner, f.severity",
                Object[].class);
        apply(scannerQuery, parts.parameters());
        Map<String, Map<Finding.Severity, Long>> byScanner = new LinkedHashMap<>();
        for (Object[] row : scannerQuery.getResultList()) {
            byScanner
                    .computeIfAbsent((String) row[0], key -> new EnumMap<>(Finding.Severity.class))
                    .merge(normalize((Finding.Severity) row[1]),
                            ((Number) row[2]).longValue(), Long::sum);
        }

        Map<String, Map<Finding.Severity, Long>> breakdown = new LinkedHashMap<>();
        if (!components.isEmpty()) {
            TypedQuery<Object[]> breakdownQuery = entityManager.createQuery(
                    "select f.component, f.severity, count(f) from Finding f where " + parts.where()
                            + " and f.component in :components group by f.component, f.severity",
                    Object[].class);
            apply(breakdownQuery, parts.parameters());
            breakdownQuery.setParameter("components", components);
            for (Object[] row : breakdownQuery.getResultList()) {
                breakdown
                        .computeIfAbsent((String) row[0], key -> new EnumMap<>(Finding.Severity.class))
                        .merge(normalize((Finding.Severity) row[1]),
                                ((Number) row[2]).longValue(), Long::sum);
            }
        }
        List<FindingAggregate.ComponentCount> componentCounts = new ArrayList<>();
        for (String component : components) {
            Map<Finding.Severity, Long> counts = breakdown.getOrDefault(component, Map.of());
            long componentTotal = counts.values().stream().mapToLong(Long::longValue).sum();
            componentCounts.add(new FindingAggregate.ComponentCount(component, componentTotal, counts));
        }
        return FindingAggregate.fromCounts(
                totalItems, bySeverity, byScanner, componentCounts, TOP_COMPONENTS);
    }

    @Override
    @Transactional
    public Optional<FindingDetail> findDetail(UUID findingId) {
        Finding finding = findingId == null ? null : Finding.findById(findingId);
        if (finding == null) {
            return Optional.empty();
        }
        Map<String, List<FindingDescriptionSource>> descriptions = descriptions(List.of(finding));
        return Optional.of(FindingDetail.of(toView(finding, descriptions)));
    }

    @Override
    public boolean updateTriage(UUID findingId, Boolean ignored, String note) {
        return findingService.updateTriage(findingId, ignored, note);
    }

    /** Bulk-loads every scanner description for the vulnerabilities of one page. */
    static Map<String, List<FindingDescriptionSource>> descriptions(List<Finding> findings) {
        List<String> vulnIds = findings.stream()
                .map(finding -> finding.vulnId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (vulnIds.isEmpty()) {
            return Map.of();
        }
        Map<String, List<FindingDescriptionSource>> byVuln = new LinkedHashMap<>();
        for (VulnerabilityDescription description
                : VulnerabilityDescription.<VulnerabilityDescription>list("vulnId in ?1", vulnIds)) {
            byVuln.computeIfAbsent(description.vulnId, key -> new ArrayList<>())
                    .add(new FindingDescriptionSource(description.scanner, description.description));
        }
        return byVuln;
    }

    static FindingView toView(Finding finding, Map<String, List<FindingDescriptionSource>> descriptions) {
        List<FindingDescriptionSource> sources = descriptions
                .getOrDefault(finding.vulnId, List.of())
                .stream()
                .sorted(Comparator.comparing(FindingDescriptionSource::scanner))
                .toList();
        // A catalog row may exist with a null text (a scanner that emitted no description),
        // and Optional cannot hold null, so the nulls are filtered before findFirst.
        String detail = sources.stream()
                .filter(source -> Objects.equals(source.scanner(), finding.scanner))
                .map(FindingDescriptionSource::description)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        return new FindingView(
                finding.id,
                finding.scanJobId,
                finding.scanner,
                finding.vulnId,
                finding.severity,
                finding.component,
                finding.version,
                finding.fixedVersion,
                detail,
                sources,
                finding.ignored,
                finding.note,
                finding.createdAt);
    }

    /**
     * Mirrors the filter of {@link FindingService#searchPage} so the summary aggregates
     * exactly the same set as the paginated list.
     */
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

    private static Finding.Severity normalize(Finding.Severity severity) {
        return severity == null ? Finding.Severity.UNKNOWN : severity;
    }

    private static void apply(TypedQuery<?> query, Map<String, Object> parameters) {
        parameters.forEach(query::setParameter);
    }

    private record QueryParts(String where, Map<String, Object> parameters) {
    }
}
