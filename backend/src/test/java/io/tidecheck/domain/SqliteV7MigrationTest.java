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
 * Executes the SQLite V7 migration against an in-memory database so the destructive part
 * (retiring every API key) and the new session table are verified without a running server.
 */
class SqliteV7MigrationTest {

    @Test
    void createsSessionsAndRetiresExistingApiKeys() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("create table users (id integer primary key autoincrement, username text not null)");
                statement.execute("""
                        create table api_keys (
                            id integer primary key autoincrement,
                            user_id integer not null references users (id) on delete cascade,
                            name text not null,
                            key_prefix text not null,
                            key_hash text not null
                        )""");
                statement.execute("insert into users (username) values ('admin')");
                statement.execute(
                        "insert into api_keys (user_id, name, key_prefix, key_hash) values (1, 'old', 'tc_old', 'hash')");
            }

            for (String sql : migrationStatements()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }

            try (Statement statement = connection.createStatement()) {
                assertEquals(0, count(statement, "select count(*) from api_keys"));
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from pragma_table_info('api_keys') where name = 'scopes'"));
                assertEquals(
                        1,
                        count(statement,
                                "select count(*) from sqlite_master where type = 'table' and name = 'sessions'"));
            }
        }
    }

    private static int count(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static List<String> migrationStatements() throws Exception {
        try (InputStream stream = SqliteV7MigrationTest.class.getResourceAsStream(
                "/db/migration/sqlite/V7__jwt_sessions_and_api_key_scopes.sql")) {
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
