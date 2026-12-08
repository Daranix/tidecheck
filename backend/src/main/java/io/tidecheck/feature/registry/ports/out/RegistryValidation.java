package io.tidecheck.feature.registry.ports.out;

public record RegistryValidation(boolean valid, String message) {
}
