package io.tidecheck.api;

import jakarta.validation.constraints.Size;

/**
 * Shared triage payload: an optional ignored flag and an optional note.
 *
 * <p>A null ignored value keeps the stored one; a null note keeps it, and a blank note clears it.
 */
public record TriageRequest(
        Boolean ignored,
        @Size(max = 500, message = "Note must be at most 500 characters") String note) {

    public boolean isEmpty() {
        return ignored == null && note == null;
    }
}
