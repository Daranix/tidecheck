package io.tidecheck.feature.mcp.domain;

import java.util.Map;

public record ProgressEvent(int progress, int total, String message, Map<String, Object> data) {
}
