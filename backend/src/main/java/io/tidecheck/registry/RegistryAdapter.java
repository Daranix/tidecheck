package io.tidecheck.registry;

import io.tidecheck.domain.Repository;

/** Strategy for one container registry provider. Validation is local: no network calls. */
public interface RegistryAdapter {

    Repository.RepositoryType type();

    Validation validate(String url, String credential);

    record Validation(boolean valid, String message) {
    }
}
