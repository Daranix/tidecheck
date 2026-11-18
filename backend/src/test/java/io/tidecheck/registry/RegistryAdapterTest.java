package io.tidecheck.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Repository.RepositoryType;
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
                Arguments.of(RepositoryType.DOCKER_HUB, "https://registry-1.docker.io/v2/", "user:token"),
                Arguments.of(RepositoryType.GHCR, "https://ghcr.io", "ghp_token"),
                Arguments.of(RepositoryType.GITLAB, "https://registry.gitlab.com", "jwt-token"),
                Arguments.of(RepositoryType.GITEA, "https://gitea.example.com", "token"),
                Arguments.of(RepositoryType.GENERIC, "https://registry.example.com", "token"),
                Arguments.of(RepositoryType.NEXUS3, "https://nexus.example.com/repository/docker/", "admin:token"),
                Arguments.of(RepositoryType.AZURE, "https://myregistry.azurecr.io", "token"),
                Arguments.of(RepositoryType.GAR, "https://europe-docker.pkg.dev/project/repo", "jwt-token"));
    }

    static Stream<Arguments> anonymousConfigurations() {
        return validConfigurations()
                .map(arguments -> Arguments.of(arguments.get()[0], arguments.get()[1]));
    }

    static Stream<Arguments> hostConstrained() {
        return Stream.of(
                RepositoryType.DOCKER_HUB, RepositoryType.GHCR, RepositoryType.GITLAB,
                RepositoryType.NEXUS3, RepositoryType.AZURE, RepositoryType.GAR)
                .map(type -> Arguments.of(type, "https://wrong.example.com"));
    }

    static Stream<Arguments> badCredentials() {
        return Stream.of(
                Arguments.of(RepositoryType.DOCKER_HUB, "https://registry-1.docker.io", "token"),
                Arguments.of(RepositoryType.GHCR, "https://ghcr.io", "bad token"),
                Arguments.of(RepositoryType.GITLAB, "https://registry.gitlab.com", "bad token"),
                Arguments.of(RepositoryType.GITEA, "https://gitea.example.com", "bad token"),
                Arguments.of(RepositoryType.GENERIC, "https://registry.example.com", "bad token"),
                Arguments.of(RepositoryType.NEXUS3, "https://nexus.example.com/repository/docker/", "token"),
                Arguments.of(RepositoryType.AZURE, "https://myregistry.azurecr.io", "bad token"),
                Arguments.of(RepositoryType.GAR, "https://europe-docker.pkg.dev/project", "bad token"));
    }

    @ParameterizedTest
    @MethodSource("validConfigurations")
    void acceptsProviderSpecificConfiguration(RepositoryType type, String url, String credential) {
        RegistryAdapter.Validation result = adapter(type).validate(url, credential);
        assertTrue(result.valid(), result.message());
        assertEquals("Configuration OK; credential available", result.message());
    }

    @ParameterizedTest
    @MethodSource("anonymousConfigurations")
    void acceptsAnonymousAccess(RepositoryType type, String url) {
        RegistryAdapter.Validation result = adapter(type).validate(url, null);
        assertTrue(result.valid(), result.message());
        assertEquals("Configuration OK; anonymous access", result.message());
    }

    @ParameterizedTest
    @MethodSource("hostConstrained")
    void rejectsWrongHost(RepositoryType type, String url) {
        RegistryAdapter.Validation result = adapter(type).validate(url, "token");
        assertFalse(result.valid());
        assertTrue(result.message().contains("does not match"), result.message());
    }

    @ParameterizedTest
    @MethodSource("badCredentials")
    void rejectsMalformedCredential(RepositoryType type, String url, String credential) {
        RegistryAdapter.Validation result = adapter(type).validate(url, credential);
        assertFalse(result.valid());
        assertTrue(result.message().contains("credential"), result.message());
    }

    @Test
    void rejectsUnsupportedSchemeAndMissingUrl() {
        RegistryAdapter adapter = adapter(RepositoryType.GENERIC);
        assertFalse(adapter.validate("ftp://registry.example.com", null).valid());
        assertFalse(adapter.validate(null, null).valid());
        assertFalse(adapter.validate("not a url", null).valid());
    }

    static RegistryAdapter adapter(RepositoryType type) {
        return ADAPTERS.stream()
                .filter(adapter -> adapter.type() == type)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No adapter for " + type));
    }
}
