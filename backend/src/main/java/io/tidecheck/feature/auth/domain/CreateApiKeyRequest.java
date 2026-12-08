package io.tidecheck.feature.auth.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateApiKeyRequest(
        @NotBlank(message = "API key name is required")
        @Size(min = 2, max = 120, message = "API key name must be between 2 and 120 characters")
        String name,
        @Positive(message = "Expiration days must be positive")
        Integer expiresInDays,
        List<String> scopes) {
}
