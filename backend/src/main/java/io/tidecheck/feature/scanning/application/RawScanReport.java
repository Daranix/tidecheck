package io.tidecheck.feature.scanning.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reads the raw scanner report stored on a scan job.
 *
 * <p>Callers treat the report as best-effort context (dashboard activity, scan health,
 * SBOM inventory): an absent or malformed report is reported as {@code null} so each
 * caller can fall back to the job status instead of failing the whole response.
 */
public final class RawScanReport {

    private RawScanReport() {
    }

    /** Parses the report, or returns {@code null} when it is empty, absent or malformed. */
    public static JsonNode parse(byte[] rawReport, ObjectMapper json) {
        if (rawReport == null || rawReport.length == 0 || json == null) {
            return null;
        }
        try {
            return json.readTree(rawReport);
        } catch (Exception malformed) {
            return null;
        }
    }
}
