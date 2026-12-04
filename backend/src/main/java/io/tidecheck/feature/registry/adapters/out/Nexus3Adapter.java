package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class Nexus3Adapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.NEXUS3;
    }

    /** Nexus3 exposes Docker repositories below /repository/<name>. */
    @Override
    protected boolean hostMatches(String host, String path) {
        return path.contains("/repository/");
    }

    @Override
    protected boolean credentialValid(String credential) {
        int separator = credential.indexOf(':');
        return separator > 0 && separator < credential.length() - 1;
    }
}
