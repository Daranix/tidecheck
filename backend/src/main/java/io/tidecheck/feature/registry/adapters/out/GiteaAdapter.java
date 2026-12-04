package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class GiteaAdapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.GITEA;
    }

    /** Gitea and Forgejo are self-hosted, so any HTTP(S) host is accepted. */
    @Override
    protected boolean hostMatches(String host, String path) {
        return true;
    }
}
