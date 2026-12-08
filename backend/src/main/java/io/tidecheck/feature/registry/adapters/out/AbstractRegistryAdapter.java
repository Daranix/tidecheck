package io.tidecheck.feature.registry.adapters.out;

import io.tidecheck.feature.registry.ports.out.RegistryValidation;
import io.tidecheck.feature.registry.ports.out.RegistryAdapter;
import java.net.URI;
import java.util.Locale;

/** Shared URL and credential checks for all registry providers. */
abstract class AbstractRegistryAdapter implements RegistryAdapter {

    private static final String OK_CREDENTIAL = "Configuration OK; credential available";
    private static final String OK_ANONYMOUS = "Configuration OK; anonymous access";

    @Override
    public final RegistryValidation validate(String url, String credential) {
        if (url == null || url.isBlank()) {
            return invalid("Registry URL is required");
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (!"https".equals(scheme) && !"http".equals(scheme)) {
                return invalid("Unsupported URL scheme: " + scheme);
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return invalid("Registry host is required");
            }
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (!hostMatches(host.toLowerCase(Locale.ROOT), path)) {
                return invalid("URL does not match " + type() + " registry");
            }
            boolean anonymous = credential == null || credential.isBlank();
            if (!anonymous && !credentialValid(credential.trim())) {
                return invalid("Invalid credential format for " + type());
            }
            return new RegistryValidation(true, anonymous ? OK_ANONYMOUS : OK_CREDENTIAL);
        } catch (IllegalArgumentException exception) {
            return invalid("Invalid configuration: " + exception.getMessage());
        }
    }

    protected abstract boolean hostMatches(String host, String path);

    /** Tokens must be single, non-blank values. User/password providers override this. */
    protected boolean credentialValid(String credential) {
        return !credential.isBlank() && !credential.chars().anyMatch(Character::isWhitespace);
    }

    private static RegistryValidation invalid(String message) {
        return new RegistryValidation(false, message);
    }
}
