package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class GhcrAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.GHCR;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return "ghcr.io".equals(host);
    }
}
