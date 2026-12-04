package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class GhcrAdapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.GHCR;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return "ghcr.io".equals(host);
    }
}
