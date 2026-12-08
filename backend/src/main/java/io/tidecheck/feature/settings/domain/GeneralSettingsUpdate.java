package io.tidecheck.feature.settings.domain;

import java.util.List;

public record GeneralSettingsUpdate(List<String> defaultScanners) {
}
