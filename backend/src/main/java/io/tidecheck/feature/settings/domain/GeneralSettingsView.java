package io.tidecheck.feature.settings.domain;

import java.util.List;

public record GeneralSettingsView(List<String> defaultScanners) {
}
