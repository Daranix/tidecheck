package io.tidecheck.registry;

import io.tidecheck.domain.Repository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Resolves the adapter for each repository type, mirroring ScannerRegistry. */
@ApplicationScoped
public class RegistryAdapters {

    private final Map<Repository.RepositoryType, RegistryAdapter> adapters;

    @Inject
    public RegistryAdapters(@Any Instance<RegistryAdapter> adapters) {
        this(toCollection(adapters));
    }

    RegistryAdapters(Collection<RegistryAdapter> adapters) {
        Map<Repository.RepositoryType, RegistryAdapter> resolved =
                new EnumMap<>(Repository.RepositoryType.class);
        for (RegistryAdapter adapter : adapters) {
            resolved.put(adapter.type(), adapter);
        }
        this.adapters = Map.copyOf(resolved);
    }

    public Optional<RegistryAdapter> get(Repository.RepositoryType type) {
        return Optional.ofNullable(adapters.get(type));
    }

    public List<Repository.RepositoryType> types() {
        return Arrays.stream(Repository.RepositoryType.values())
                .filter(adapters::containsKey)
                .toList();
    }

    private static Collection<RegistryAdapter> toCollection(Instance<RegistryAdapter> instance) {
        return instance.stream().toList();
    }
}
