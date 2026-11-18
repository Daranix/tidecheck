package io.tidecheck.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScannerParsingTest {

    private static final ScanTarget TARGET = new ScanTarget("registry/app:1", "amd64", null);

    @Test
    void parsesTrivyVulnerabilities() {
        String json = """
                {"Results":[{"Target":"app","Vulnerabilities":[
                  {"VulnerabilityID":"CVE-1","Severity":"HIGH","PkgName":"openssl",
                   "InstalledVersion":"1.0","Description":"issue"}]}]}
                """;
        TrivyAdapter adapter = new TrivyAdapter(process(json), new ObjectMapper(), "scanners", "amd64");
        ScanReport report = adapter.scan(TARGET);
        assertEquals(1, report.findings().size());
        NormalizedFinding finding = report.findings().getFirst();
        assertEquals("CVE-1", finding.vulnId());
        assertEquals(Severity.HIGH, finding.severity());
        assertEquals("openssl", finding.component());
    }

    @Test
    void parsesGrypeMatches() {
        String json = """
                {"matches":[{"vulnerability":{"id":"GHSA-1","severity":"Critical",
                  "description":"rce"},"artifact":{"name":"lodash","version":"4.0"}}]}
                """;
        GrypeAdapter adapter = new GrypeAdapter(process(json), new ObjectMapper(), "scanners", "amd64");
        ScanReport report = adapter.scan(TARGET);
        assertEquals(Severity.CRITICAL, report.findings().getFirst().severity());
        assertEquals("lodash", report.findings().getFirst().component());
    }

    @Test
    void parsesSyftArtifactsAsInfo() {
        String json = """
                {"artifacts":[{"name":"zlib","version":"1.3","purl":"pkg:apk/zlib@1.3"}]}
                """;
        SyftAdapter adapter = new SyftAdapter(process(json), new ObjectMapper(), "scanners", "amd64");
        ScanReport report = adapter.scan(TARGET);
        assertEquals(Severity.INFO, report.findings().getFirst().severity());
        assertEquals("pkg:apk/zlib@1.3", report.findings().getFirst().vulnId());
    }

    @Test
    void parsesDockleAlerts() {
        String json = """
                {"details":[{"code":"DKL-DI-0001","level":"WARN","title":"root",
                  "alerts":[{"message":"runs as root"}]}]}
                """;
        DockleAdapter adapter = new DockleAdapter(process(json), new ObjectMapper(), "scanners", "amd64");
        ScanReport report = adapter.scan(TARGET);
        assertEquals(Severity.MEDIUM, report.findings().getFirst().severity());
        assertEquals("runs as root", report.findings().getFirst().detail());
    }

    @Test
    void recordsStderrAsWarning() {
        ScannerProcess fake = (executable, arguments) -> new ScannerProcess.ProcessResult(
                0, "{}".getBytes(StandardCharsets.UTF_8), "notice".getBytes(StandardCharsets.UTF_8));
        TrivyAdapter adapter = new TrivyAdapter(fake, new ObjectMapper(), "scanners", "amd64");
        ScanReport report = adapter.scan(TARGET);
        assertTrue(report.warnings().stream().anyMatch(warning -> warning.contains("notice")));
    }

    private static ScannerProcess process(String json) {
        return (executable, arguments) -> new ScannerProcess.ProcessResult(
                0, json.getBytes(StandardCharsets.UTF_8), new byte[0]);
    }

}
