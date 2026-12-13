package io.tidecheck.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Executes the consolidated SQLite schema against an in-memory database so both dialects keep
 * the UUID identifier shape without a running server.
 */
class SqliteSchemaMigrationTest {

    @Test
    void consolidatedSchemaUsesUuidIdentifiers() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            for (String sql : statements("/db/migration/sqlite/V1__schema.sql")) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
            try (Statement statement = connection.createStatement()) {
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from sqlite_master where type = 'table' and name = 'sessions'"));
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from pragma_table_info('api_keys') where name = 'scopes'"));
                assertEquals(
                        0,
                        count(statement,
                                "select count(*) from pragma_table_info('images') where name = 'id' and lower(type) <> 'text'"));
                assertEquals(
                        0,
                        count(statement,
                                "select count(*) from pragma_table_info('scan_jobs') where name = 'image_id' and lower(type) <> 'text'"));
            }
        }
    }

    @Test
    void fixedVersionMigrationIsAdditiveAndKeepsExistingFindings() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            execute(connection, "/db/migration/sqlite/V1__schema.sql");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        "insert into images (id, reference) values ('img-1', 'registry/app:1')");
                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners) values ('job-1', 'img-1', 'trivy')");
                statement.executeUpdate(
                        "insert into vulnerability_descriptions (vuln_id, scanner, description)"
                                + " values ('CVE-1', 'trivy', 'issue')");
                statement.executeUpdate(
                        "insert into findings (id, scan_job_id, scanner, vuln_id, severity, component, version)"
                                + " values ('finding-1', 'job-1', 'trivy', 'CVE-1', 'HIGH', 'openssl', '1.0')");
            }
            execute(connection, "/db/migration/sqlite/V2__scan_partial_status.sql");
            execute(connection, "/db/migration/sqlite/V3__finding_fixed_version.sql");

            try (Statement statement = connection.createStatement()) {
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from pragma_table_info('findings')"
                                        + " where name = 'fixed_version' and lower(type) = 'text' and \"notnull\" = 0"));
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from findings where id = 'finding-1' and fixed_version is null"));
            }
        }
    }

    /**
     * S5: CANCELLED is a valid scan-job state and at most one QUEUED/RUNNING job exists per
     * image. The table rebuild must keep child findings (foreign keys are enforced here, as in
     * production) and every existing row/column of scan_jobs.
     */
    @Test
    void cancelledStatusMigrationKeepsFindingsAndAllowsOneActiveScanPerImage() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            execute(connection, "/db/migration/sqlite/V1__schema.sql");
            execute(connection, "/db/migration/sqlite/V2__scan_partial_status.sql");
            execute(connection, "/db/migration/sqlite/V3__finding_fixed_version.sql");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        "insert into images (id, reference) values ('img-1', 'registry/app:1')");
                statement.executeUpdate(
                        "insert into images (id, reference) values ('img-2', 'registry/app:2')");
                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status, partial)"
                                + " values ('job-1', 'img-1', 'trivy', 'COMPLETED', 1)");
                // A pre-existing duplicate pair: the migration must keep the newest active one.
                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-a', 'img-1', 'trivy', 'RUNNING')");
                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-b', 'img-1', 'trivy', 'RUNNING')");
                statement.executeUpdate(
                        "insert into vulnerability_descriptions (vuln_id, scanner, description)"
                                + " values ('CVE-1', 'trivy', 'issue')");
                statement.executeUpdate(
                        "insert into findings (id, scan_job_id, scanner, vuln_id, severity, component, version)"
                                + " values ('finding-1', 'job-1', 'trivy', 'CVE-1', 'HIGH', 'openssl', '1.0')");
                // Production connections enforce foreign keys; the rebuild must not cascade.
                statement.execute("pragma foreign_keys = on");
            }

            execute(connection, "/db/migration/sqlite/V4__scan_job_cancelled_status.sql");

            try (Statement statement = connection.createStatement()) {
                assertEquals(
                        1,
                        count(statement, "select count(*) from findings where id = 'finding-1'"),
                        "the rebuild must not cascade-delete findings");
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from scan_jobs where id = 'job-1' and status = 'COMPLETED' and partial = 1"),
                        "existing jobs and columns must survive the rebuild");
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from scan_jobs where image_id = 'img-1'"
                                        + " and status in ('QUEUED', 'RUNNING')"),
                        "duplicate active scans must be reconciled before the unique guard");
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from scan_jobs where id = 'job-b' and status = 'RUNNING'"),
                        "the newest active job must be kept");
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from scan_jobs where id = 'job-a'"
                                        + " and status = 'CANCELLED' and finished_at is not null"),
                        "the older duplicate must be cancelled");
                assertEquals(
                        0,
                        count(statement, "select count(*) from pragma_foreign_key_check"),
                        foreignKeyViolations(statement));

                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-cancelled', 'img-1', 'trivy', 'CANCELLED')");
                assertEquals(
                        1,
                        count(statement, "select count(*) from scan_jobs where id = 'job-cancelled'"),
                        "CANCELLED must satisfy the widened check");

                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-active', 'img-2', 'trivy', 'QUEUED')");
                assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-second-active', 'img-2', 'trivy', 'RUNNING')"),
                        "a second active scan for the same image must be rejected");
                statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-other-cancelled', 'img-2', 'trivy', 'CANCELLED')");
                assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "insert into scan_jobs (id, image_id, scanners, status)"
                                + " values ('job-unknown', 'img-2', 'trivy', 'BOGUS')"),
                        "unknown statuses must still be rejected");
            }
        }
    }

    private static void execute(Connection connection, String resource) throws Exception {
        for (String sql : statements(resource)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static String foreignKeyViolations(Statement statement) throws Exception {
        StringBuilder rows = new StringBuilder();
        try (ResultSet result = statement.executeQuery("select * from pragma_foreign_key_check")) {
            while (result.next()) {
                rows.append('[').append(result.getString(1)).append(' ')
                        .append(result.getString(2)).append(' ')
                        .append(result.getString(3)).append(' ')
                        .append(result.getString(4)).append(']');
            }
        }
        return rows.toString();
    }

    private static int count(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static List<String> statements(String resource) throws Exception {
        try (InputStream stream = SqliteSchemaMigrationTest.class.getResourceAsStream(resource)) {
            String script = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            String withoutComments = script.lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .reduce("", (left, right) -> left + right + "\n");
            List<String> statements = new ArrayList<>();
            for (String statement : withoutComments.split(";")) {
                if (!statement.isBlank()) {
                    statements.add(statement.trim());
                }
            }
            return statements;
        }
    }
}
