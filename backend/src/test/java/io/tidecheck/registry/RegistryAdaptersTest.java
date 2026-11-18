package io.tidecheck.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Repository.RepositoryType;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistryAdaptersTest {

    @Test
    void exposesEveryProviderInEnumOrder() {
        RegistryAdapters registry = new RegistryAdapters(RegistryAdapterTest.ADAPTERS);

        assertEquals(Arrays.asList(RepositoryType.values()), registry.types());
    }

    @Test
    void resolvesEachProvider() {
        RegistryAdapters registry = new RegistryAdapters(RegistryAdapterTest.ADAPTERS);

        for (RepositoryType type : RepositoryType.values()) {
            assertTrue(registry.get(type).isPresent(), type.name());
            assertEquals(type, registry.get(type).orElseThrow().type());
        }
    }

    @Test
    void ignoresUnknownAdapters() {
        RegistryAdapters registry = new RegistryAdapters(List.of());

        assertTrue(registry.types().isEmpty());
        assertTrue(registry.get(RepositoryType.GENERIC).isEmpty());
    }
}
