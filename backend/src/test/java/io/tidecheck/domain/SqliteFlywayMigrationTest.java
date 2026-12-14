package io.tidecheck.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.datasource.DataSourceConfig;
import io.tidecheck.datasource.SqliteFlywayConfigurationCustomizer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Applies the real SQLite migration tree through Flyway, the way the application does at
 * startup. The V4 table rebuild mixes a non-transactional PRAGMA with transactional DDL,
 * which Flyway rejects unless {@link SqliteFlywayConfigurationCustomizer} enables mixed mode
 * for the SQLite datasource.
 */
class SqliteFlywayMigrationTest {

    @TempDir
    Path tempDir;

    @Test
    void configurationCustomizerEnablesMixedModeOnlyForSqlite() throws Exception {
        String properties =
                Files.readString(Path.of("src/main/resources/application.properties"));
        assertFalse(
                properties.contains("quarkus.flyway.mixed="),
                "Quarkus Flyway ignores quarkus.flyway.mixed; configure mixed mode via FlywayConfigurationCustomizer");

        FluentConfiguration postgresConfig = Flyway.configure();
        new SqliteFlywayConfigurationCustomizer(new DataSourceConfig("postgresql"))
                .customize(postgresConfig);
        assertFalse(postgresConfig.isMixed());

        FluentConfiguration sqliteConfig = Flyway.configure();
        new SqliteFlywayConfigurationCustomizer(new DataSourceConfig("sqlite"))
                .customize(sqliteConfig);
        assertTrue(sqliteConfig.isMixed());
    }

    @Test
    void everySqliteMigrationAppliesThroughFlywayWithCustomizer() {
        String url = sqliteUrl("fresh.db");
        FluentConfiguration config = Flyway.configure()
                .dataSource(url, null, null)
                .locations("classpath:db/migration/sqlite");
        new SqliteFlywayConfigurationCustomizer(new DataSourceConfig("sqlite"))
                .customize(config);
        assertTrue(config.isMixed());

        Flyway flyway = config.load();
        assertDoesNotThrow(flyway::migrate);
        assertEquals(4, flyway.info().applied().length);
    }

    @Test
    void upgradeFromV3ToV4ThroughFlywayPreservesFindings() throws Exception {
        String url = sqliteUrl("upgrade-v3.db");
        SqliteFlywayConfigurationCustomizer customizer =
                new SqliteFlywayConfigurationCustomizer(new DataSourceConfig("sqlite"));

        FluentConfiguration v3Config = Flyway.configure()
                .dataSource(url, null, null)
                .locations("classpath:db/migration/sqlite")
                .target("3");
        customizer.customize(v3Config);
        v3Config.load().migrate();

        try (Connection connection = DriverManager.getConnection(url);
                Statement statement = connection.createStatement()) {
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

        FluentConfiguration v4Config = Flyway.configure()
                .dataSource(url, null, null)
                .locations("classpath:db/migration/sqlite");
        customizer.customize(v4Config);
        Flyway flyway = v4Config.load();

        assertDoesNotThrow(flyway::migrate);
        assertEquals(4, flyway.info().applied().length);

        try (Connection connection = DriverManager.getConnection(url);
                Statement statement = connection.createStatement()) {
            assertEquals(1, count(statement, "select count(*) from findings where id = 'finding-1'"));
            assertEquals(0, count(statement, "select count(*) from pragma_foreign_key_check"));
        }
    }

    private String sqliteUrl(String filename) {
        return "jdbc:sqlite:"
                + tempDir.resolve(filename).toString().replace('\\', '/')
                + "?foreign_keys=on&journal_mode=WAL&busy_timeout=10000";
    }

    private static int count(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }
}
