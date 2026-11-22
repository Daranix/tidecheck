package io.tidecheck.api;

import java.util.Map;

/** Validation failure carrying per-field messages mapped to HTTP 400 with a {@code fields} object. */
public class FieldValidationException extends RuntimeException {

    private final Map<String, String> fields;

    public FieldValidationException(String message, Map<String, String> fields) {
        super(message);
        this.fields = fields == null ? Map.of() : Map.copyOf(fields);
    }

    public Map<String, String> fields() {
        return fields;
    }
}
