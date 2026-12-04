package io.tidecheck.feature.registry.ports.out;

import io.tidecheck.domain.ContainerRegistry;
import java.util.List;
import java.util.Optional;

/** Resolves the provider strategy for a registry type without exposing the adapters. */
public interface RegistryValidatorPort {

    Optional<RegistryAdapter> get(ContainerRegistry.RegistryType type);

    List<ContainerRegistry.RegistryType> types();
}
