package io.tidecheck.feature.registry.domain;

import io.tidecheck.domain.ContainerRegistry;
import java.time.Instant;
import java.util.UUID;

public record ContainerRegistryView(
        UUID id,
        String name,
        String url,
        ContainerRegistry.RegistryType registryType,
        String credentialFingerprint,
        Instant createdAt) {
}
