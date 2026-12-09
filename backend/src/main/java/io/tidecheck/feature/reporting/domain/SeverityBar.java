package io.tidecheck.feature.reporting.domain;

/** One row of the severity chart: a label, a proportional bar and the absolute count. */
public record SeverityBar(String cssClass, String label, String color, int count, int percent) {
}
