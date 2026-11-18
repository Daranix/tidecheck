package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;
import java.util.Set;

@Singleton
public class DockerHubAdapter extends AbstractRegistryAdapter {

    private static final Set<String> HOSTS = Set.of(
            "docker.io", "index.docker.io", "registry-1.docker.io");

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.DOCKER_HUB;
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
