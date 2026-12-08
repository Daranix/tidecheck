package io.tidecheck.feature.registry.ports.out;

import io.tidecheck.domain.ContainerRegistry;

/** Strategy for one container registry provider. RegistryValidation is local: no network calls. */
public interface RegistryAdapter {

    ContainerRegistry.RegistryType type();

    RegistryValidation validate(String url, String credential);

}
