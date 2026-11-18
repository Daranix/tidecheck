package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class AzureAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.AZURE;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return host.endsWith(".azurecr.io");
    }
}
