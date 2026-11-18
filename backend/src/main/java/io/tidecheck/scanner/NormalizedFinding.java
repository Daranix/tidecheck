package io.tidecheck.scanner;

public record NormalizedFinding(
        String scanner,
        String vulnId,
        Severity severity,
        String component,
        String version,
        String detail) {

    public NormalizedFinding {
        if (vulnId == null || vulnId.isBlank()) {
            throw new IllegalArgumentException("vulnId is required");
        }
        if (component == null || component.isBlank()) {
            throw new IllegalArgumentException("component is required");
        }
    }
}
