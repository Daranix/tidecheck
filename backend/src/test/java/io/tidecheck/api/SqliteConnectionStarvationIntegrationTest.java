package io.tidecheck.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import java.sql.Connection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import jakarta.inject.Inject;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Regression guard for the SQLite deployment: with a single pooled connection, one long holder
 * (a scan persisting findings, a nested transaction) starves every other request until the
 * acquisition timeout, which surfaced as 500s on the API and the MCP endpoint.
 */
@QuarkusTest
@Tag("integration")
@TestProfile(ApiIntegrationSupport.SqliteTestProfile.class)
class SqliteConnectionStarvationIntegrationTest extends ApiIntegrationSupport {

    @Inject
    DataSource dataSource;

    @Test
    void apiRequestsAreServedWhileAnotherConnectionIsHeld() throws Exception {
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Throwable[] holderFailure = new Throwable[1];
        Thread holder = new Thread(() -> {
            try (Connection connection = dataSource.getConnection()) {
                connection.createStatement().executeQuery("select 1").close();
                holding.countDown();
                release.await(30, TimeUnit.SECONDS);
            } catch (Throwable failure) {
                holderFailure[0] = failure;
            }
        });
        holder.start();
        assertTrue(holding.await(10, TimeUnit.SECONDS), "the holder should get a connection");
        try {
            given()
                    .cookie("tc_access", loginCookie())
                    .when().get("/api/settings")
                    .then()
                    .statusCode(200);
        } finally {
            release.countDown();
            holder.join();
        }
        if (holderFailure[0] != null) {
            throw new AssertionError("holder failed", holderFailure[0]);
        }
    }
}
