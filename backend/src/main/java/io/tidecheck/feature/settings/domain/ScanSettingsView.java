package io.tidecheck.feature.settings.domain;

/**
 * Effective scan worker concurrency plus the live queue it drains.
 *
 * @param maxConcurrentScans effective workers per scheduling cycle (stored override or environment default)
 * @param pendingScans jobs waiting in the {@code QUEUED} state
 * @param runningScans jobs currently in the {@code RUNNING} state
 */
public record ScanSettingsView(int maxConcurrentScans, int pendingScans, int runningScans) {
}
