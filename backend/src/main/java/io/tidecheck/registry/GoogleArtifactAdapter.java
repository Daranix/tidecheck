package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class GoogleArtifactAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.GAR;
    }

    @Override
    protected boolean hostMatches(String host, String path) {
        return host.endsWith(".pkg.dev");
    }
}
