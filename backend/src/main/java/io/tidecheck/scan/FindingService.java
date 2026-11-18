package io.tidecheck.scan;

import io.tidecheck.domain.Finding;
import io.tidecheck.scanner.NormalizedFinding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;

@ApplicationScoped
public class FindingService {

    @Transactional
    public void persist(Long jobId, List<NormalizedFinding> findings) {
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
    public boolean updateStatus(Long findingId, Finding.Status status) {
        Finding finding = Finding.findById(findingId);
        if (finding == null) {
            return false;
        }
        finding.status = status;
        finding.updatedAt = Instant.now();
        return true;
    }

    public List<Finding> search(Finding.Severity severity, Finding.Status status, Long imageId) {
        StringBuilder query = new StringBuilder("1=1");
        java.util.List<Object> parameters = new java.util.ArrayList<>();
        if (severity != null) {
            query.append(" and severity = ?").append(parameters.size() + 1);
            parameters.add(severity);
        }
        if (status != null) {
            query.append(" and status = ?").append(parameters.size() + 1);
            parameters.add(status);
        }
        if (imageId != null) {
            query.append(" and scanJobId in (select id from ScanJob where imageId = ?")
                    .append(parameters.size() + 1).append(")");
            parameters.add(imageId);
        }
        return Finding.find(
                        query.toString(),
                        io.quarkus.panache.common.Sort.by("id").descending(),
                        parameters.toArray())
                .list();
    }
}
