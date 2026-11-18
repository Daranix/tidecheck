package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class GiteaAdapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.GITEA;
    }

    /** Gitea and Forgejo are self-hosted, so any HTTP(S) host is accepted. */
    @Override
    protected boolean hostMatches(String host, String path) {
        return true;
    }
}
