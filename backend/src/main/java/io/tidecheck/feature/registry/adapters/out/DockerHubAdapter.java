package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.domain.ContainerRegistry;
import jakarta.inject.Singleton;
import java.util.Set;

@Singleton
public class DockerHubAdapter extends AbstractRegistryAdapter {

    private static final Set<String> HOSTS = Set.of(
            "docker.io", "index.docker.io", "registry-1.docker.io");

    @Override
    public ContainerRegistry.RegistryType type() {
        return ContainerRegistry.RegistryType.DOCKER_HUB;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return HOSTS.contains(host);
    }

    @Override
    protected boolean credentialValid(String credential) {
        int separator = credential.indexOf(':');
        return separator > 0 && separator < credential.length() - 1;
    }
}
