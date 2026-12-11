package io.tidecheck.feature.triage.adapters.out;

import io.tidecheck.feature.scanning.domain.ScanFindingPage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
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
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

/** Driven adapter: maps the existing Panache-backed finding service to the triage port. */
@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class PanacheFindingRepository implements FindingRepositoryPort {

    /** How many components the summary ranks; the UI renders exactly this many bars. */
    static final int TOP_COMPONENTS = 5;

    private final FindingService findingService;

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
    public FindingAggregate summarize(
            Finding.Severity severity,
            Boolean ignored,
            UUID imageId,
            UUID scanJobId,
            String query) {
        // The summary describes the full filtered set, so it reuses the unpaginated
        // search instead of a page; no description join is needed to count.
        List<FindingView> views = findingService.search(
                        severity, ignored, imageId, scanJobId, query, null, null)
                .stream()
                .map(finding -> toView(finding, Map.of()))
                .toList();
        return FindingAggregate.of(views, TOP_COMPONENTS);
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
}
