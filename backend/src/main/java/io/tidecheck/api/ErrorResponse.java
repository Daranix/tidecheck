package io.tidecheck.api;

import java.util.Map;

/** Shared JSON body for REST validation and operation errors. */
public record ErrorResponse(
        String error,
        Map<String, String> fields) {
}
