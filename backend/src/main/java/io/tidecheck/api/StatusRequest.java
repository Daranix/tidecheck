package io.tidecheck.api;

import jakarta.validation.constraints.NotBlank;

/** Shared triage-status payload used by finding and code-finding endpoints. */
public record StatusRequest(@NotBlank(message = "status is required") String status) {
}
