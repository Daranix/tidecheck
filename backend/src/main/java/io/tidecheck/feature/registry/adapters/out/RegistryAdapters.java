package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.feature.scanning.adapters.out.ScannerRegistry;
import io.tidecheck.feature.registry.ports.out.RegistryValidatorPort;
import io.tidecheck.feature.registry.ports.out.RegistryAdapter;
import io.tidecheck.domain.ContainerRegistry;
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
public class RegistryAdapters implements RegistryValidatorPort {

    private final Map<ContainerRegistry.RegistryType, RegistryAdapter> adapters;

    @Inject
    public RegistryAdapters(@Any Instance<RegistryAdapter> adapters) {
        this(toCollection(adapters));
    }

    RegistryAdapters(Collection<RegistryAdapter> adapters) {
        Map<ContainerRegistry.RegistryType, RegistryAdapter> resolved =
                new EnumMap<>(ContainerRegistry.RegistryType.class);
        for (RegistryAdapter adapter : adapters) {
            resolved.put(adapter.type(), adapter);
        }
        this.adapters = Map.copyOf(resolved);
    }

    public Optional<RegistryAdapter> get(ContainerRegistry.RegistryType type) {
        return Optional.ofNullable(adapters.get(type));
    }

    public List<ContainerRegistry.RegistryType> types() {
        return Arrays.stream(ContainerRegistry.RegistryType.values())
                .filter(adapters::containsKey)
                .toList();
    }

    private static Collection<RegistryAdapter> toCollection(Instance<RegistryAdapter> instance) {
        return instance.stream().toList();
    }
}
