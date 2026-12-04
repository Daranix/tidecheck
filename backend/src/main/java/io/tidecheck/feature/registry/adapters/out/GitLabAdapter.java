package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;

@Singleton
public class GitLabAdapter extends AbstractRegistryAdapter {

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.GITLAB;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return "registry.gitlab.com".equals(host) || host.matches("registry\\.[^.]+\\.gitlab\\.com");
    }
}
