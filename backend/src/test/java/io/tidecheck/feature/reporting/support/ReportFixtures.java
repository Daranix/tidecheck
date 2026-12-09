package io.tidecheck.feature.reporting.support;

import io.tidecheck.feature.reporting.domain.Branding;
import io.tidecheck.feature.reporting.domain.ReportFinding;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Shared report model inputs for the reporting tests. */
public final class ReportFixtures {

    public static final UUID SCAN_JOB_ID = UUID.fromString("018f4c1e-7d2a-7c3b-9a4e-1f2d3c4b5a69");

    private ReportFixtures() {
    }

    public static ScanReportSource source() {
        return new ScanReportSource(
                SCAN_JOB_ID,
                "docker.io/library/nginx:1.27",
                "sha256:9f8e7d6c5b4a",
                "COMPLETED",
                List.of("trivy", "grype"),
                "admin",
                Instant.parse("2026-01-01T10:00:00Z"),
                Instant.parse("2026-01-01T10:00:05Z"),
                Instant.parse("2026-01-01T10:02:05Z"),
                true,
                List.of(
                        new ReportFinding(
                                "CVE-2024-0001", Severity.CRITICAL, "trivy", "openssl", "3.0.1",
                                "Heap overflow in the TLS handshake", "OPEN"),
                        new ReportFinding(
                                "CVE-2024-0002", Severity.HIGH, "grype", "zlib", "1.2.13",
                                "Out-of-bounds read while inflating", "TRIAGED"),
                        new ReportFinding(
                                "CVE-2024-0003", Severity.LOW, "grype", "zlib", null, null, "IGNORED")));
    }

    public static Branding branding() {
        return new Branding("Acme Security", "", "Confidential", "#123456");
    }
}
