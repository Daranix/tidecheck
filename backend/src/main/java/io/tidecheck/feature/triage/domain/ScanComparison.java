package io.tidecheck.feature.triage.domain;

import io.tidecheck.domain.Finding;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Difference of the findings of two scan jobs.
 *
 * <p>A finding is identified by its vulnerability, component and, when the scanner reported
 * one, the installed version. Repeated rows that several scanners produced for the same
 * identity collapse into one entry, keeping the most severe severity.
 */
public record ScanComparison(
        List<Entry> newFindings,
        List<Entry> fixedFindings,
        List<Entry> persistentFindings) {

    public record Entry(String vulnId, String component, String version, Finding.Severity severity) {
    }

    public ScanComparison {
        newFindings = newFindings == null ? List.of() : List.copyOf(newFindings);
        fixedFindings = fixedFindings == null ? List.of() : List.copyOf(fixedFindings);
        persistentFindings = persistentFindings == null ? List.of() : List.copyOf(persistentFindings);
    }

    public static ScanComparison of(List<FindingView> baseline, List<FindingView> candidate) {
        Map<String, Entry> before = index(baseline);
        Map<String, Entry> after = index(candidate);
        List<Entry> added = new ArrayList<>();
        List<Entry> persistent = new ArrayList<>();
        for (Map.Entry<String, Entry> entry : after.entrySet()) {
            if (before.containsKey(entry.getKey())) {
                persistent.add(entry.getValue());
            } else {
                added.add(entry.getValue());
            }
        }
        List<Entry> fixed = new ArrayList<>();
        for (Map.Entry<String, Entry> entry : before.entrySet()) {
            if (!after.containsKey(entry.getKey())) {
                fixed.add(entry.getValue());
            }
        }
        return new ScanComparison(added, fixed, persistent);
    }

    /** Identity of a finding: vulnerability, component and the version only when present. */
    static String key(FindingView finding) {
        String version = finding.version() == null ? "" : finding.version().trim();
        return finding.vulnId() + "\u0000" + finding.component()
                + (version.isEmpty() ? "" : "\u0000" + version);
    }

    private static Map<String, Entry> index(List<FindingView> findings) {
        Map<String, Entry> indexed = new LinkedHashMap<>();
        if (findings == null) {
            return indexed;
        }
        for (FindingView finding : findings) {
            if (finding == null) {
                continue;
            }
            Entry entry = new Entry(
                    finding.vulnId(),
                    finding.component(),
                    blankToNull(finding.version()),
                    finding.severity());
            indexed.merge(key(finding), entry,
                    (existing, incoming) -> severityRank(incoming.severity()) < severityRank(existing.severity())
                            ? incoming
                            : existing);
        }
        return indexed;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** Lower ordinal is more severe; a null severity ranks last. */
    private static int severityRank(Finding.Severity severity) {
        return severity == null ? Finding.Severity.values().length : severity.ordinal();
    }
}
