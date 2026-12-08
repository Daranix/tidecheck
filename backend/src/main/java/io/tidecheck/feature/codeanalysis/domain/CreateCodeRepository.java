package io.tidecheck.feature.codeanalysis.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCodeRepository(
        @NotBlank(message = "Code repository name is required") @Size(max = 120) String name,
        @NotBlank(message = "Git URL is required") @Size(max = 2048) String gitUrl,
        @Size(max = 255) String branch,
        @Size(max = 2048) String credential,
        Boolean clearCredential) {
}
