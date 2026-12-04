package io.tidecheck.feature.auth.application;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.Locale;
import java.util.Optional;
import org.jboss.logging.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Single-provider OpenID Connect settings. The provider is inert unless
 * {@code TIDECHECK_OIDC_ENABLED=true}; a half-configured provider aborts startup instead of
 * leaving an operator with a broken sign-in screen.
 */
@ApplicationScoped
public class OidcSettings {

    private static final Logger LOG = Logger.getLogger(OidcSettings.class);

    private final boolean enabled;
    private final String issuerUrl;
    private final String clientId;
    private final String clientSecret;
    private final String providerName;
    private final boolean jitProvision;
    private final boolean linkByEmail;

    @Inject
    public OidcSettings(
            @ConfigProperty(name = "tidecheck.oidc.enabled", defaultValue = "false") boolean enabled,
            @ConfigProperty(name = "tidecheck.oidc.issuer-url") Optional<String> issuerUrl,
            @ConfigProperty(name = "tidecheck.oidc.client-id") Optional<String> clientId,
            @ConfigProperty(name = "tidecheck.oidc.client-secret") Optional<String> clientSecret,
            @ConfigProperty(name = "tidecheck.oidc.provider-name") Optional<String> providerName,
            @ConfigProperty(name = "tidecheck.oidc.jit-provision", defaultValue = "true") boolean jitProvision,
            @ConfigProperty(name = "tidecheck.oidc.link-by-email", defaultValue = "false") boolean linkByEmail) {
        this(
                enabled,
                issuerUrl.orElse(""),
                clientId.orElse(""),
                clientSecret.orElse(""),
                providerName.orElse("Single sign-on"),
                jitProvision,
                linkByEmail);
    }

    public OidcSettings(
            boolean enabled,
            String issuerUrl,
            String clientId,
            String clientSecret,
            String providerName,
            boolean jitProvision,
            boolean linkByEmail) {
        this.enabled = enabled;
        this.issuerUrl = trimToEmpty(issuerUrl);
        this.clientId = trimToEmpty(clientId);
        this.clientSecret = trimToEmpty(clientSecret);
        this.providerName = providerName == null || providerName.isBlank() ? "Single sign-on" : providerName.trim();
        this.jitProvision = jitProvision;
        this.linkByEmail = linkByEmail;
    }

    void validateAtStartup(@Observes StartupEvent event) {
        validateConfiguration();
    }

    public void validateConfiguration() {
        if (!enabled) {
            LOG.infof("OpenID Connect is disabled; only local accounts can sign in");
            return;
        }
        if (issuerUrl.isBlank()) {
            throw new IllegalStateException(
                    "TIDECHECK_OIDC_ENABLED=true requires TIDECHECK_OIDC_ISSUER_URL");
        }
        if (clientId.isBlank()) {
            throw new IllegalStateException(
                    "TIDECHECK_OIDC_ENABLED=true requires TIDECHECK_OIDC_CLIENT_ID");
        }
        if (clientSecret.isBlank()) {
            throw new IllegalStateException(
                    "TIDECHECK_OIDC_ENABLED=true requires TIDECHECK_OIDC_CLIENT_SECRET");
        }
        LOG.infof("OpenID Connect enabled for issuer %s (%s)", issuerUrl, providerName);
    }

    public boolean enabled() {
        return enabled && !issuerUrl.isBlank() && !clientId.isBlank() && !clientSecret.isBlank();
    }

    public String issuerUrl() {
        return issuerUrl;
    }

    public String providerName() {
        return providerName;
    }

    public boolean jitProvision() {
        return jitProvision;
    }

    public boolean linkByEmail() {
        return linkByEmail;
    }

    /** Issuers are compared without a trailing slash; providers are inconsistent about it. */
    public boolean matchesIssuer(String candidate) {
        return normalize(issuerUrl).equals(normalize(candidate));
    }

    private static String normalize(String value) {
        String trimmed = trimToEmpty(value).toLowerCase(Locale.ROOT);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
