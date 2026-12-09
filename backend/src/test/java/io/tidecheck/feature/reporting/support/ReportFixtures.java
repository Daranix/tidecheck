package io.tidecheck.feature.reporting.support;

import io.tidecheck.feature.reporting.domain.Branding;
import io.tidecheck.feature.reporting.domain.CodeReportFinding;
import io.tidecheck.feature.reporting.domain.CodeReportSource;
import io.tidecheck.feature.reporting.domain.ReportFinding;
import io.tidecheck.feature.reporting.domain.ScanReportSource;
import io.tidecheck.feature.scanning.domain.Severity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Shared report model inputs for the reporting tests. */
public final class ReportFixtures {

    public static final UUID SCAN_JOB_ID = UUID.fromString("018f4c1e-7d2a-7c3b-9a4e-1f2d3c4b5a69");
    public static final UUID CODE_REPOSITORY_ID = UUID.fromString("018f4c1e-8a1b-7c3b-9a4e-2f3d4c5b6a70");
    public static final UUID CODE_JOB_ID = UUID.fromString("018f4c1e-9b2c-7c3b-9a4e-3f4d5c6b7a71");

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
                                "Heap overflow in the TLS handshake", false, null),
                        new ReportFinding(
                                "CVE-2024-0002", Severity.HIGH, "grype", "zlib", "1.2.13",
                                "Out-of-bounds read while inflating", false, "upstream fix pending"),
                        new ReportFinding(
                                "CVE-2024-0003", Severity.LOW, "grype", "zlib", null, null,
                                true, "accepted risk: not reachable")));
    }

    public static CodeReportSource codeSource() {
        return new CodeReportSource(
                CODE_REPOSITORY_ID,
                "payments-service",
                "https://github.com/acme/payments.git",
                "main",
                "abcdef1234567890",
                CODE_JOB_ID,
                "COMPLETED",
                Instant.parse("2026-01-03T09:00:00Z"),
                Instant.parse("2026-01-03T09:00:04Z"),
                Instant.parse("2026-01-03T09:01:04Z"),
                42,
                1200,
                List.of(
                        new CodeReportFinding(
                                "java.lang.security.audit.xxe",
                                Severity.HIGH,
                                "src/main/java/App.java",
                                10,
                                12,
                                "Avoid XML parsing without protections",
                                "DocumentBuilderFactory.newInstance();",
                                false,
                                null),
                        new CodeReportFinding(
                                "javascript.lang.security.audit.no-eval",
                                Severity.LOW,
                                "web/app.js",
                                4,
                                4,
                                "Avoid dynamic evaluation",
                                null,
                                true,
                                "accepted risk: sandboxed input")));
    }

    public static Branding branding() {
        return new Branding("Acme Security", "", "Confidential", "#123456");
    }
}
