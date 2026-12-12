package io.tidecheck.feature.settings.domain;

/** Request to change the runtime scan worker concurrency. */
public record ScanSettingsUpdate(Integer maxConcurrentScans) {
}
