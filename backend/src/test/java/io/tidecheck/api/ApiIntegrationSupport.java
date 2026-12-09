package io.tidecheck.api;

import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.auth.domain.AuthSource;
import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.tidecheck.domain.CodeAnalysisFile;
import io.tidecheck.domain.CodeAnalysisFileContent;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.CodeRule;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.VulnerabilityDescription;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scheduling.adapters.out.ScheduledScanTrigger;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import io.quarkus.narayana.jta.QuarkusTransaction;
import org.junit.jupiter.api.BeforeEach;
import jakarta.transaction.Transactional;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;


/** Shared fixtures and database reset for the API integration tests. */
abstract class ApiIntegrationSupport {

    public static final class SqliteTestProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "sqlite";
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of();
        }
    }

    @Inject
    ScanJobService jobService;

    @Inject
    ScheduledScanTrigger scheduledScanTrigger;

    @Inject
    EntityManager em;

    /**
     * The test profile shares one in-memory SQLite database for the whole class, so each test
     * starts from an empty state. The bootstrap admin (and its settings) is preserved because
     * every test signs in as it.
     */
    @BeforeEach
    void resetDatabase() {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createNativeQuery("PRAGMA defer_foreign_keys = ON").executeUpdate();
            List<String> keep = List.of("users", "user_identities", "app_settings", "flyway_schema_history");
            @SuppressWarnings("unchecked")
            List<String> tables = em.createNativeQuery(
                    "select name from sqlite_master where type = 'table' and name not like 'sqlite_%'")
                    .getResultList();
            for (String table : tables) {
                if (!keep.contains(table)) {
                    em.createNativeQuery("delete from \"" + table + "\"").executeUpdate();
                }
            }
            em.createNativeQuery(
                    "delete from user_identities where user_id in (select id from users where username <> 'admin')")
                    .executeUpdate();
            em.createNativeQuery("delete from users where username <> 'admin'").executeUpdate();
        });
    }

    @Transactional
    Image persistImage(String reference) {
        Image image = new Image();
        image.reference = reference;
        image.architecture = "amd64";
        image.persist();
        return image;
    }

    @Transactional
    FixtureIds persistDashboardFixture() {
        return persistDashboardFixture("integration/dashboard-fixture:1.0");
    }

    @Transactional
    FixtureIds persistDashboardFixture(String reference) {
        Image image = new Image();
        image.reference = reference;
        image.architecture = "amd64";
        image.persist();

        ScanJob job = new ScanJob();
        job.imageId = image.id;
        job.status = ScanJob.Status.COMPLETED;
        job.scanners = new String[] {"trivy"};
        job.triggeredBy = "user";
        job.persist();

        Finding finding = new Finding();
        finding.scanJobId = job.id;
        finding.scanner = "trivy";
        finding.vulnId = "CVE-2026-9999";
        finding.severity = Finding.Severity.HIGH;
        finding.component = "openssl";
        finding.version = "3.0.1";
        persistDescription("CVE-2026-9999", "trivy", "Integration test finding");
        finding.persist();

        return new FixtureIds(image.id, job.id, finding.id);
    }

    @Transactional
    CodeFindingFixture persistCodeFindingFixture() {
        CodeRepository repository = new CodeRepository();
        repository.name = "Code Findings Repository";
        repository.gitUrl = "https://github.com/code-findings/repository.git";
        repository.persist();

        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = repository.id;
        job.status = CodeAnalysisJob.Status.COMPLETED;
        job.branch = "main";
        job.persist();

        CodeAnalysisFinding older = new CodeAnalysisFinding();
        older.jobId = job.id;
        older.ruleId = "javascript.lang.security.audit.no-eval";
        older.severity = "MEDIUM";
        older.filePath = "src/legacy.ts";
        older.startLine = 4;
        older.endLine = 4;
        persistRule("javascript.lang.security.audit.no-eval", "Avoid dynamic evaluation.");
        older.persist();

        CodeAnalysisFinding latest = new CodeAnalysisFinding();
        latest.jobId = job.id;
        latest.ruleId = "javascript.lang.security.audit.eval-detected";
        latest.severity = "HIGH";
        latest.filePath = "src/auth.ts";
        latest.startLine = 12;
        latest.endLine = 12;
        persistRule("javascript.lang.security.audit.eval-detected", "Avoid evaluating user input.");
        latest.persist();

        return new CodeFindingFixture(repository.id, job.id, latest.id, older.id);
    }

    @Transactional
    CodeAnalysisFileFixture persistCodeAnalysisFileFixture() {
        CodeRepository repository = new CodeRepository();
        repository.name = "File Content Repository";
        repository.gitUrl = "https://github.com/code-findings/file-content.git";
        repository.persist();

        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = repository.id;
        job.status = CodeAnalysisJob.Status.COMPLETED;
        job.branch = "main";
        job.commit = "abc123";
        job.persist();

        CodeAnalysisFile file = new CodeAnalysisFile();
        file.jobId = job.id;
        file.filePath = "src/auth.ts";
        file.language = "TypeScript";
        file.lineCount = 3;
        file.persist();

        CodeAnalysisFileContent content = new CodeAnalysisFileContent();
        content.jobId = job.id;
        content.filePath = "src/auth.ts";
        content.content = "const user = input()\neval(userInput)\nreturn user\n";
        content.truncated = false;
        content.persist();

        CodeAnalysisFinding finding = new CodeAnalysisFinding();
        finding.jobId = job.id;
        finding.ruleId = "javascript.lang.security.audit.eval-detected";
        finding.severity = "HIGH";
        finding.filePath = "src/auth.ts";
        finding.startLine = 2;
        finding.endLine = 2;
        persistRule("javascript.lang.security.audit.eval-detected", "Avoid evaluating user input.");
        finding.persist();

        return new CodeAnalysisFileFixture(repository.id, job.id, finding.id);
    }

    @Transactional
    CodeAnalysisJob persistOldCodeAnalysisJob(
            UUID codeRepositoryId, CodeAnalysisJob.Status status, Instant createdAt) {
        CodeAnalysisJob job = new CodeAnalysisJob();
        job.codeRepositoryId = codeRepositoryId;
        job.status = status;
        job.branch = "main";
        job.commit = "old-commit";
        job.createdAt = createdAt;
        job.finishedAt = createdAt.plusSeconds(10);
        if (status == CodeAnalysisJob.Status.FAILED) {
            job.errorMessage = "git clone failed";
        }
        job.persist();

        if (status == CodeAnalysisJob.Status.COMPLETED) {
            CodeAnalysisFinding finding = new CodeAnalysisFinding();
            finding.jobId = job.id;
            finding.ruleId = "javascript.lang.security.audit.eval-detected";
            finding.severity = "LOW";
            finding.filePath = "src/auth.ts";
            finding.startLine = 2;
            finding.endLine = 2;
            persistRule("javascript.lang.security.audit.eval-detected", "Avoid evaluating user input.");
            finding.persist();
        }
        return job;
    }

    @Transactional
    void persistDescription(String vulnId, String scanner, String description) {
        VulnerabilityDescription existing = VulnerabilityDescription
                .<VulnerabilityDescription>find("vulnId = ?1 and scanner = ?2", vulnId, scanner)
                .firstResult();
        if (existing != null) {
            return;
        }
        VulnerabilityDescription created = new VulnerabilityDescription();
        created.vulnId = vulnId;
        created.scanner = scanner;
        created.description = description;
        created.persist();
    }

    @Transactional
    void persistRule(String ruleId, String message) {
        if (CodeRule.findById(ruleId) != null) {
            return;
        }
        CodeRule rule = new CodeRule();
        rule.ruleId = ruleId;
        rule.message = message;
        rule.persist();
    }

    @Transactional
    void deleteCodeAnalysisJobs(UUID... jobIds) {
        for (UUID jobId : jobIds) {
            CodeAnalysisFinding.delete("jobId", jobId);
            CodeAnalysisFileContent.delete("jobId", jobId);
            CodeAnalysisFile.delete("jobId", jobId);
            CodeAnalysisJob.deleteById(jobId);
        }
    }

    @Transactional
    void deleteCodeAnalysisFixture(UUID codeRepositoryId, UUID jobId) {
        CodeAnalysisFinding.delete("jobId", jobId);
        CodeAnalysisFileContent.delete("jobId", jobId);
        CodeAnalysisFile.delete("jobId", jobId);
        CodeAnalysisJob.deleteById(jobId);
        CodeRepository.deleteById(codeRepositoryId);
    }

    @Transactional
    OverviewFixture persistScanOverviewFixture() {
        Image image = new Image();
        image.reference = "integration/overview-latest:1.0";
        image.architecture = "amd64";
        image.persist();

        ScanJob older = new ScanJob();
        older.imageId = image.id;
        older.status = ScanJob.Status.COMPLETED;
        older.scanners = new String[] {"trivy"};
        older.triggeredBy = "user";
        older.createdAt = Instant.now().minusSeconds(120);
        older.persist();

        ScanJob latest = new ScanJob();
        latest.imageId = image.id;
        latest.status = ScanJob.Status.FAILED;
        latest.scanners = new String[] {"trivy", "grype"};
        latest.triggeredBy = "scheduler";
        latest.errorMessage = "trivy: boom";
        latest.persist();

        return new OverviewFixture(image.id, older.id, latest.id);
    }

    @Transactional
    UUID persistRunningJob(UUID imageId) {
        ScanJob job = new ScanJob();
        job.imageId = imageId;
        job.status = ScanJob.Status.RUNNING;
        job.scanners = new String[] {"trivy"};
        job.triggeredBy = "user";
        job.startedAt = Instant.now();
        job.persist();
        return job.id;
    }

    record FixtureIds(UUID imageId, UUID jobId, UUID findingId) {
    }

    record CodeFindingFixture(
            UUID codeRepositoryId, UUID jobId, UUID firstFindingId, UUID secondFindingId) {
    }

    record CodeAnalysisFileFixture(
            UUID codeRepositoryId, UUID jobId, UUID findingId) {
    }

    record OverviewFixture(UUID imageId, UUID olderJobId, UUID latestJobId) {
    }

    static String loginCookie() {
        return loginCookie("admin", "s3cret");
    }

    static String loginCookie(String username, String password) {
        return given()
                .contentType("application/json")
                .body(Map.of("username", username, "password", password))
                .when().post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie("tc_access");
    }
}
