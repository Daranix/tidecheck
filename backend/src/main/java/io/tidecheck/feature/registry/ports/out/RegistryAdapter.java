package io.tidecheck.feature.registry.ports.out;

import io.tidecheck.domain.ContainerRegistry;

/** Strategy for one container registry provider. Validation is local: no network calls. */
public interface RegistryAdapter {

    ContainerRegistry.RegistryType type();

    Validation validate(String url, String credential);

    record Validation(boolean valid, String message) {
    }
}
