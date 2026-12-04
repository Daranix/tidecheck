package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class AzureAdapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.AZURE;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return host.endsWith(".azurecr.io");
    }
}
