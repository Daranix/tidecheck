package io.tidecheck.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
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

    private static void execute(Connection connection, String resource) throws Exception {
        for (String sql : statements(resource)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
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
