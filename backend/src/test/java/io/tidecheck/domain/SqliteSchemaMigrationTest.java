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
