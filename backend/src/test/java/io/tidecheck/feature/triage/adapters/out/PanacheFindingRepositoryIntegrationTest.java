package io.tidecheck.feature.triage.adapters.out;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.domain.VulnerabilityDescription;
import io.tidecheck.feature.triage.domain.FindingAggregate;
import io.tidecheck.feature.triage.ports.out.FindingRepositoryPort;
import jakarta.inject.Inject;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Proves the summary aggregates the whole filtered set in the database: more findings
 * than the 500-row API maximum are persisted, and the figures still describe all of them.
 */
@QuarkusTest
@Tag("integration")
@TestProfile(PanacheFindingRepositoryIntegrationTest.SqliteProfile.class)
class PanacheFindingRepositoryIntegrationTest {

    public static final class SqliteProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "sqlite";
        }
    }

    /** More rows than the 500-row maximum a page can return. */
    private static final int FINDINGS = 600;
    private static final int COMPONENTS = 30;

    @Inject
    FindingRepositoryPort findings;

    @Test
    void aggregatesTheWholeSetBeyondOnePage() {
        Fixture fixture = persistFindings();
        try {
            FindingAggregate summary = findings.summarize(null, null, null, fixture.jobId(), null);

            assertEquals(FINDINGS, summary.totalItems());
            long severitySum = summary.bySeverity().values().stream()
                    .mapToLong(Long::longValue)
                    .sum();
            assertEquals(FINDINGS, severitySum);
            for (Finding.Severity severity : Finding.Severity.values()) {
                assertEquals(100, summary.bySeverity().get(severity), severity.name());
            }

            assertEquals(FINDINGS, summary.byScanner().values().stream()
                    .flatMap(counts -> counts.values().stream())
                    .mapToLong(Long::longValue)
                    .sum());
            assertEquals(100, summary.byScanner().get("trivy").get(Finding.Severity.CRITICAL));

            assertEquals(PanacheFindingRepository.TOP_COMPONENTS, summary.topComponents().size());
            assertEquals("component-00", summary.topComponents().get(0).component());
            assertEquals(FINDINGS / COMPONENTS, summary.topComponents().get(0).total());
            assertEquals(
                    FINDINGS / COMPONENTS,
                    summary.topComponents().get(0).bySeverity().values().stream()
                            .mapToLong(Long::longValue)
                            .sum());
        } finally {
            deleteFixture(fixture);
        }
    }

    private record Fixture(UUID imageId, UUID jobId) {
    }

    private Fixture persistFindings() {
        return QuarkusTransaction.requiringNew().call(() -> {
            Image image = new Image();
            image.reference = "integration/summary-sql:1.0";
            image.architecture = "amd64";
            image.persist();

            ScanJob job = new ScanJob();
            job.imageId = image.id;
            job.status = ScanJob.Status.COMPLETED;
            job.scanners = new String[] {"trivy"};
            job.triggeredBy = "user";
            job.persist();

            Finding.Severity[] severities = Finding.Severity.values();
            for (int i = 0; i < FINDINGS; i++) {
                String vulnId = "CVE-2026-" + (9_000 + i / COMPONENTS);
                describe(vulnId);
                Finding finding = new Finding();
                finding.scanJobId = job.id;
                finding.scanner = "trivy";
                finding.vulnId = vulnId;
                finding.severity = severities[i % severities.length];
                finding.component = String.format("component-%02d", i % COMPONENTS);
                finding.version = "1.0";
                finding.persist();
            }
            return new Fixture(image.id, job.id);
        });
    }

    private void describe(String vulnId) {
        if (VulnerabilityDescription.count("vulnId = ?1 and scanner = ?2", vulnId, "trivy") > 0) {
            return;
        }
        VulnerabilityDescription description = new VulnerabilityDescription();
        description.vulnId = vulnId;
        description.scanner = "trivy";
        description.description = "synthetic finding for the summary aggregate test";
        description.persist();
    }

    private void deleteFixture(Fixture fixture) {
        QuarkusTransaction.requiringNew().run(() -> {
            Finding.delete("scanJobId", fixture.jobId());
            ScanJob.deleteById(fixture.jobId());
            Image.deleteById(fixture.imageId());
            VulnerabilityDescription.delete("vulnId like ?1", "CVE-2026-9%");
        });
    }
}
