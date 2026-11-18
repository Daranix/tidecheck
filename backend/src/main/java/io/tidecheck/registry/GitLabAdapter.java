package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class GitLabAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.GITLAB;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return "registry.gitlab.com".equals(host) || host.matches("registry\\.[^.]+\\.gitlab\\.com");
    }
}
