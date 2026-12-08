package io.tidecheck.feature.codeanalysis.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Payload for the pre-save connectivity check. {@code credential} is the value typed in the
 * form; when it is empty and {@code codeRepositoryId} is given, the stored secret is reused.
 */
public record GitConnectivityRequest(
        @NotBlank(message = "Git URL is required") @Size(max = 2048) String gitUrl,
        @Size(max = 2048) String credential,
        UUID codeRepositoryId) {
}
