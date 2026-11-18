package io.tidecheck.scanner;

import java.util.List;

public record ScanReport(
        String scanner, byte[] rawReport, List<NormalizedFinding> findings, List<String> warnings) {

    public ScanReport {
        findings = List.copyOf(findings);
        warnings = List.copyOf(warnings);
    }
}
