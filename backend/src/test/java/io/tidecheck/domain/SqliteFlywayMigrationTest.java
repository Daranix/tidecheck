package io.tidecheck.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Applies the real SQLite migration tree through Flyway, the way the application does at
 * startup. The V4 table rebuild mixes a non-transactional PRAGMA with transactional DDL,
 * which Flyway rejects unless mixing is allowed, so this test pins both the script and the
 * configuration that makes it runnable.
 */
class SqliteFlywayMigrationTest {

    @TempDir
    Path tempDir;

    @Test
    void everySqliteMigrationAppliesThroughFlyway() throws Exception {
        String properties =
                Files.readString(Path.of("src/main/resources/application.properties"));
        assertTrue(
                properties.contains("%sqlite.quarkus.flyway.mixed=true"),
                "SQLite migrations mix a PRAGMA with DDL, so quarkus.flyway.mixed must be enabled");

        String url = "jdbc:sqlite:"
                + tempDir.resolve("tidecheck.db").toString().replace('\\', '/')
                + "?foreign_keys=on&journal_mode=WAL&busy_timeout=10000";

        Flyway flyway = Flyway.configure()
                .dataSource(url, null, null)
                .locations("classpath:db/migration/sqlite")
                .mixed(true)
                .load();

        assertDoesNotThrow(flyway::migrate);
        assertEquals(4, flyway.info().applied().length);
    }
}
