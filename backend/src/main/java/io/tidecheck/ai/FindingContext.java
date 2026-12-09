package io.tidecheck.ai;

import io.tidecheck.domain.Finding;

record FindingContext(
        Finding finding,
        String imageReference,
        String imageArchitecture,
        String description) {
}
