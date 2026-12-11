package io.tidecheck.domain;

import java.util.UUID;
import io.tidecheck.feature.scanning.domain.Severity;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "findings")
public class Finding extends IdentityEntity {

    @Column(name = "scan_job_id", nullable = false)
    public UUID scanJobId;

    @Column(nullable = false)
    public String scanner;

    @Column(name = "vuln_id", nullable = false)
    public String vulnId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Severity severity = Severity.UNKNOWN;

    @Column(nullable = false)
    public String component;

    public String version;

    /** Version that fixes the vulnerability, when the scanner reports one; never guessed. */
    public String fixedVersion;

    /** Accepted risk marker: informational only, it never removes the finding from a report. */
    @Column(nullable = false)
    public boolean ignored = false;

    /** Optional free-text note, used as the justification when a finding is ignored. */
    public String note;

    @Column(nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(nullable = false)
    public Instant updatedAt = Instant.now();

    public enum Severity {
        CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN
    }
}
