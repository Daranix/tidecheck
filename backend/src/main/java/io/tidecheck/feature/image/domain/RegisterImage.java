package io.tidecheck.feature.image.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterImage(
        @NotBlank(message = "Image reference is required") @Size(max = 512) String reference,
        @Size(max = 16) String architecture) {
}
