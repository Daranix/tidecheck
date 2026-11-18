package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.inject.Singleton;

@Singleton
public class Nexus3Adapter extends AbstractRegistryAdapter {

    @Override
    public Repository.RepositoryType type() {
        return Repository.RepositoryType.NEXUS3;
    }

    /** Nexus3 exposes Docker repositories below /repository/<name>. */
    @Override
    protected boolean hostMatches(String host, String path) {
        return path.contains("/repository/");
    }

    @Override
    protected boolean credentialValid(String credential) {
        int separator = credential.indexOf(':');
        return separator > 0 && separator < credential.length() - 1;
    }
}
