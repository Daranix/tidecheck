package io.tidecheck.feature.scanning.domain;

import io.tidecheck.feature.scanning.ports.out.Scanner;
import java.util.List;

public record ScanReport(
        String scanner, byte[] rawReport, List<NormalizedFinding> findings, List<String> warnings) {

    public ScanReport {
        findings = List.copyOf(findings);
        warnings = List.copyOf(warnings);
    }
}
