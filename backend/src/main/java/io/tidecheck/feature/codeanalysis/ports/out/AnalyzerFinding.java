package io.tidecheck.feature.codeanalysis.ports.out;

/** One static-analysis finding, independent of the tool that produced it. */
public record AnalyzerFinding(
        String ruleId,
        String severity,
        String filePath,
        int startLine,
        int endLine,
        String message,
        String codeSnippet,
        /** True when the reported path or snippet was cut at the diagnostic text limit. */
        boolean truncated) {
}
