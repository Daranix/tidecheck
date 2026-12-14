package io.tidecheck.feature.codeanalysis.domain;

import java.util.Locale;

/** Focus mode for whole-repository AI deep audits. */
public enum RepoAuditFocus {
    SECURITY_AUDIT,
    AUTH_FLOWS,
    REMEDIATION_PATCHES;

    public static RepoAuditFocus fromWire(String raw) {
        if (raw == null || raw.isBlank()) {
            return SECURITY_AUDIT;
        }
        String normalized = raw.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        try {
            return valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown audit focus: " + raw, exception);
        }
    }
}
