package io.tidecheck.feature.scanning.domain;

import io.tidecheck.domain.ScanJob;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/**
 * Per-scanner outcomes of a scan job, derived from the raw report it stored. The raw
 * report is the single record of what each scanner actually did: a scanner entry with
 * an {@code error} field failed even when another scanner let the job complete.
 */
public final class ScannerOutcomes {

    private ScannerOutcomes() {
    }

    public record Entry(String scanner, ScanJob.Status status) {
    }

    public static List<Entry> from(String[] scanners, ScanJob.Status jobStatus, JsonNode artifacts) {
        if (scanners == null || jobStatus == null) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        for (String scanner : scanners) {
            if (scanner != null && !scanner.isBlank()) {
                entries.add(new Entry(scanner, outcomeOf(scanner, jobStatus, artifacts)));
            }
        }
        return List.copyOf(entries);
    }

    private static ScanJob.Status outcomeOf(
            String scanner, ScanJob.Status jobStatus, JsonNode artifacts) {
        if (jobStatus == ScanJob.Status.QUEUED
                || jobStatus == ScanJob.Status.RUNNING
                || jobStatus == ScanJob.Status.CANCELLED) {
            return jobStatus;
        }
        JsonNode entry = artifacts == null ? null : artifacts.get(scanner);
        if (entry != null && entry.isObject() && entry.hasNonNull("error")) {
            return ScanJob.Status.FAILED;
        }
        if (entry != null && !entry.isNull()) {
            return ScanJob.Status.COMPLETED;
        }
        return jobStatus == ScanJob.Status.FAILED
                ? ScanJob.Status.FAILED
                : ScanJob.Status.COMPLETED;
    }
}
