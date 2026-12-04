package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class GoogleArtifactAdapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.GAR;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return host.endsWith(".pkg.dev");
    }
}
