package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class GenericAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.GENERIC;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return true;
    }
}
