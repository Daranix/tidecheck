package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.feature.registry.ports.out.RegistryValidation;
import io.tidecheck.feature.registry.ports.out.RegistryAdapter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.ContainerRegistry.RegistryType;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class RegistryAdapterTest {

    static final List<RegistryAdapter> ADAPTERS = List.of(
            new DockerHubAdapter(), new GhcrAdapter(), new GitLabAdapter(), new GiteaAdapter(),
            new GenericAdapter(), new Nexus3Adapter(), new AzureAdapter(),
            new GoogleArtifactAdapter());

    static Stream<Arguments> validConfigurations() {
        return Stream.of(
                Arguments.of(RegistryType.DOCKER_HUB, "https://registry-1.docker.io/v2/", "user:token"),
                Arguments.of(RegistryType.GHCR, "https://ghcr.io", "ghp_token"),
                Arguments.of(RegistryType.GITLAB, "https://registry.gitlab.com", "jwt-token"),
                Arguments.of(RegistryType.GITEA, "https://gitea.example.com", "token"),
                Arguments.of(RegistryType.GENERIC, "https://registry.example.com", "token"),
                Arguments.of(RegistryType.NEXUS3, "https://nexus.example.com/repository/docker/", "admin:token"),
                Arguments.of(RegistryType.AZURE, "https://myregistry.azurecr.io", "token"),
                Arguments.of(RegistryType.GAR, "https://europe-docker.pkg.dev/project/repo", "jwt-token"));
    }

    static Stream<Arguments> anonymousConfigurations() {
        return validConfigurations()
                .map(arguments -> Arguments.of(arguments.get()[0], arguments.get()[1]));
    }

    static Stream<Arguments> hostConstrained() {
        return Stream.of(
                RegistryType.DOCKER_HUB, RegistryType.GHCR, RegistryType.GITLAB,
                RegistryType.NEXUS3, RegistryType.AZURE, RegistryType.GAR)
                .map(type -> Arguments.of(type, "https://wrong.example.com"));
    }

    static Stream<Arguments> badCredentials() {
        return Stream.of(
                Arguments.of(RegistryType.DOCKER_HUB, "https://registry-1.docker.io", "token"),
                Arguments.of(RegistryType.GHCR, "https://ghcr.io", "bad token"),
                Arguments.of(RegistryType.GITLAB, "https://registry.gitlab.com", "bad token"),
                Arguments.of(RegistryType.GITEA, "https://gitea.example.com", "bad token"),
                Arguments.of(RegistryType.GENERIC, "https://registry.example.com", "bad token"),
                Arguments.of(RegistryType.NEXUS3, "https://nexus.example.com/repository/docker/", "token"),
                Arguments.of(RegistryType.AZURE, "https://myregistry.azurecr.io", "bad token"),
                Arguments.of(RegistryType.GAR, "https://europe-docker.pkg.dev/project", "bad token"));
    }

    @ParameterizedTest
    @MethodSource("validConfigurations")
    void acceptsProviderSpecificConfiguration(RegistryType type, String url, String credential) {
        RegistryValidation result = adapter(type).validate(url, credential);
        assertTrue(result.valid(), result.message());
        assertEquals("Configuration OK; credential available", result.message());
    }

    @ParameterizedTest
    @MethodSource("anonymousConfigurations")
    void acceptsAnonymousAccess(RegistryType type, String url) {
        RegistryValidation result = adapter(type).validate(url, null);
        assertTrue(result.valid(), result.message());
        assertEquals("Configuration OK; anonymous access", result.message());
    }

    @ParameterizedTest
    @MethodSource("hostConstrained")
    void rejectsWrongHost(RegistryType type, String url) {
        RegistryValidation result = adapter(type).validate(url, "token");
        assertFalse(result.valid());
        assertTrue(result.message().contains("does not match"), result.message());
    }

    @ParameterizedTest
    @MethodSource("badCredentials")
    void rejectsMalformedCredential(RegistryType type, String url, String credential) {
        RegistryValidation result = adapter(type).validate(url, credential);
        assertFalse(result.valid());
        assertTrue(result.message().contains("credential"), result.message());
    }

    @Test
    void rejectsUnsupportedSchemeAndMissingUrl() {
        RegistryAdapter adapter = adapter(RegistryType.GENERIC);
        assertFalse(adapter.validate("ftp://registry.example.com", null).valid());
        assertFalse(adapter.validate(null, null).valid());
        assertFalse(adapter.validate("not a url", null).valid());
    }

    static RegistryAdapter adapter(RegistryType type) {
        return ADAPTERS.stream()
                .filter(adapter -> adapter.type() == type)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No adapter for " + type));
    }
}
