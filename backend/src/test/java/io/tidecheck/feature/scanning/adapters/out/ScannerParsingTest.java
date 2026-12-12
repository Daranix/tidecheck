package io.tidecheck.feature.scanning.adapters.out;

import io.tidecheck.feature.scanning.ports.out.ProcessResult;
import io.tidecheck.feature.scanning.ports.out.ScannerProcess;
import io.tidecheck.feature.scanning.domain.ScanTarget;
import io.tidecheck.feature.scanning.domain.ScanReport;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.domain.NormalizedFinding;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        TrivyAdapter adapter = new TrivyAdapter(process(json), new ObjectMapper());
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
        GrypeAdapter adapter = new GrypeAdapter(process(json), new ObjectMapper());
        ScanReport report = adapter.scan(TARGET);
        assertEquals(Severity.CRITICAL, report.findings().getFirst().severity());
        assertEquals("lodash", report.findings().getFirst().component());
    }

    @Test
    void parsesTrivyFixedVersion() {
        String json = """
                {"Results":[{"Target":"app","Vulnerabilities":[
                  {"VulnerabilityID":"CVE-1","Severity":"HIGH","PkgName":"openssl",
                   "InstalledVersion":"1.0","FixedVersion":"1.0.2","Description":"issue"}]}]}
                """;
        TrivyAdapter adapter = new TrivyAdapter(process(json), new ObjectMapper());

        NormalizedFinding finding = adapter.scan(TARGET).findings().getFirst();

        assertEquals("1.0.2", finding.fixedVersion());
    }

    @Test
    void leavesTrivyFixedVersionNullWhenItIsNotReported() {
        String json = """
                {"Results":[{"Target":"app","Vulnerabilities":[
                  {"VulnerabilityID":"CVE-1","Severity":"HIGH","PkgName":"openssl",
                   "InstalledVersion":"1.0","FixedVersion":"","Description":"issue"}]}]}
                """;
        TrivyAdapter adapter = new TrivyAdapter(process(json), new ObjectMapper());

        NormalizedFinding finding = adapter.scan(TARGET).findings().getFirst();

        assertNull(finding.fixedVersion());
    }

    @Test
    void parsesGrypeFirstFixedVersion() {
        String json = """
                {"matches":[{"vulnerability":{"id":"GHSA-1","severity":"Critical",
                  "description":"rce","fix":{"versions":["4.17.21","4.17.22"],"state":"fixed"}},
                  "artifact":{"name":"lodash","version":"4.0"}}]}
                """;
        GrypeAdapter adapter = new GrypeAdapter(process(json), new ObjectMapper());

        NormalizedFinding finding = adapter.scan(TARGET).findings().getFirst();

        assertEquals("4.17.21", finding.fixedVersion());
    }

    @Test
    void leavesGrypeFixedVersionNullWithoutAFix() {
        String json = """
                {"matches":[{"vulnerability":{"id":"GHSA-1","severity":"Critical",
                  "description":"rce"},"artifact":{"name":"lodash","version":"4.0"}}]}
                """;
        GrypeAdapter adapter = new GrypeAdapter(process(json), new ObjectMapper());

        NormalizedFinding finding = adapter.scan(TARGET).findings().getFirst();

        assertNull(finding.fixedVersion());
    }

    @Test
    void parsesSyftArtifactsAsInfo() {
        String json = """
                {"artifacts":[{"name":"zlib","version":"1.3","purl":"pkg:apk/zlib@1.3"}]}
                """;
        SyftAdapter adapter = new SyftAdapter(process(json), new ObjectMapper());
        ScanReport report = adapter.scan(TARGET);
        assertEquals(Severity.INFO, report.findings().getFirst().severity());
        assertEquals("pkg:apk/zlib@1.3", report.findings().getFirst().vulnId());
    }

    @Test
    void parsesDockleStringAlertsAndObjectAlerts() {
        String json = """
                {"details":[
                  {"code":"DKL-DI-0001","level":"WARN","title":"root",
                   "alerts":[{"message":"runs as root"}]},
                  {"code":"CIS-DI-0005","level":"INFO","title":"content trust",
                   "alerts":["export DOCKER_CONTENT_TRUST=1"]}
                ]}
                """;
        DockleAdapter adapter = new DockleAdapter(process(json), new ObjectMapper());
        ScanReport report = adapter.scan(TARGET);
        assertEquals(2, report.findings().size());
        assertEquals(Severity.MEDIUM, report.findings().get(0).severity());
        assertEquals("runs as root", report.findings().get(0).detail());
        assertEquals(Severity.INFO, report.findings().get(1).severity());
        assertEquals("export DOCKER_CONTENT_TRUST=1", report.findings().get(1).detail());
    }

    @Test
    void grypeArgumentsDoNotPassUnsupportedExitCodeFlag() {
        GrypeAdapter adapter = new GrypeAdapter(process("{}"), new ObjectMapper());
        List<String> args = adapter.arguments(TARGET);
        assertFalse(args.contains("--exit-code"));
        assertTrue(args.contains("-o"));
        assertTrue(args.contains("json"));
    }

    @Test
    void nonZeroExitWithPartialJsonIsAFailure() {
        String partial = """
                {"Results":[{"Target":"app","Vulnerabilities":[
                  {"VulnerabilityID":"CVE-1","Severity":"HIGH","PkgName":"openssl"}]}]}
                """;
        ScannerProcess failing = (executable, arguments) -> new ProcessResult(
                1, partial.getBytes(StandardCharsets.UTF_8),
                "unable to fetch layer".getBytes(StandardCharsets.UTF_8));
        TrivyAdapter adapter = new TrivyAdapter(failing, new ObjectMapper());

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> adapter.scan(TARGET));

        assertTrue(ex.getMessage().contains("exit code 1"));
        assertTrue(ex.getMessage().contains("unable to fetch layer"));
    }

    @Test
    void zeroExitWithJsonParsesFindings() {
        String json = """
                {"Results":[{"Target":"app","Vulnerabilities":[
                  {"VulnerabilityID":"CVE-1","Severity":"HIGH","PkgName":"openssl"}]}]}
                """;
        TrivyAdapter adapter = new TrivyAdapter(process(json), new ObjectMapper());

        ScanReport report = adapter.scan(TARGET);

        assertEquals(1, report.findings().size());
        assertEquals("CVE-1", report.findings().getFirst().vulnId());
    }

    @Test
    void nonZeroExitWithNonJsonOutputThrowsWithExitCode() {
        ScannerProcess failing = (executable, arguments) -> new ProcessResult(
                2, "fatal error".getBytes(StandardCharsets.UTF_8), "bad flag".getBytes(StandardCharsets.UTF_8));
        GrypeAdapter adapter = new GrypeAdapter(failing, new ObjectMapper());
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> adapter.scan(TARGET));
        assertTrue(ex.getMessage().contains("exit code 2"));
        assertTrue(ex.getMessage().contains("bad flag"));
    }

    @Test
    void recordsStderrAsWarning() {
        ScannerProcess fake = (executable, arguments) -> new ProcessResult(
                0, "{}".getBytes(StandardCharsets.UTF_8), "notice".getBytes(StandardCharsets.UTF_8));
        TrivyAdapter adapter = new TrivyAdapter(fake, new ObjectMapper());
        ScanReport report = adapter.scan(TARGET);
        assertTrue(report.warnings().stream().anyMatch(warning -> warning.contains("notice")));
    }

    private static ScannerProcess process(String json) {
        return (executable, arguments) -> new ProcessResult(
                0, json.getBytes(StandardCharsets.UTF_8), new byte[0]);
    }

}
