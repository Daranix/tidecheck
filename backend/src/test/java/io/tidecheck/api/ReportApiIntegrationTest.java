package io.tidecheck.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@QuarkusTest
@Tag("integration")
@TestProfile(ApiIntegrationSupport.SqliteTestProfile.class)
class ReportApiIntegrationTest extends ApiIntegrationSupport {

    @Test
    void downloadsTheThreeReportTypesForAPersistedScan() throws IOException {
        FixtureIds fixture = persistDashboardFixture();
        String cookie = loginCookie();

        for (String type : List.of("executive", "technical", "combined")) {
            byte[] pdf = given()
                    .cookie("tc_access", cookie)
                    .queryParam("type", type)
                    .queryParam("locale", "en")
                    .when().get("/api/scans/{id}/report", fixture.jobId())
                    .then()
                    .statusCode(200)
                    .header("Content-Type", containsString("application/pdf"))
                    .header("Content-Disposition",
                            containsString("tidecheck-" + type + "-report-" + fixture.jobId()))
                    .extract().asByteArray();

            assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.ISO_8859_1));
            String text = extractText(pdf);
            assertTrue(text.contains("CVE-2026-9999"), type + " should contain the finding");
            assertTrue(text.contains("integration/dashboard-fixture:1.0"),
                    type + " should contain the image reference");
            if (!"executive".equals(type)) {
                assertTrue(text.contains("Technical details"), type + " should contain the findings");
            }
            if (!"technical".equals(type)) {
                assertTrue(text.contains("Executive summary"), type + " should contain the summary");
            }
        }
    }

    @Test
    void rejectsAnUnknownScanAndAnUnknownReportType() {
        String cookie = loginCookie();

        given().cookie("tc_access", cookie)
                .when().get("/api/scans/{id}/report", UUID.randomUUID())
                .then().statusCode(404);

        given().cookie("tc_access", cookie)
                .queryParam("type", "summary")
                .when().get("/api/scans/{id}/report", UUID.randomUUID())
                .then().statusCode(400);
    }

    private static String extractText(byte[] pdf) throws IOException {
        try (PDDocument document = PDDocument.load(pdf)) {
            assertTrue(document.getNumberOfPages() >= 1);
            return new PDFTextStripper().getText(document);
        }
    }
}
