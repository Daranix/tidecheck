package io.tidecheck.feature.registry.domain;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateContainerRegistry(
        @NotBlank(message = "Registry name is required") @Size(max = 120) String name,
        @NotBlank(message = "Registry URL is required") @Size(max = 512) String url,
        ContainerRegistry.RegistryType registryType,
        @Size(max = 2048) String credential,
        Boolean clearCredential) {
}
