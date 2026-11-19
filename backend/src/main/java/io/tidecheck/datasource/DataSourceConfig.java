package io.tidecheck.datasource;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Datasource seam supporting PostgreSQL (default) and SQLite.
 */
@ApplicationScoped
public class DataSourceConfig {

    private final String kind;

    @Inject
    public DataSourceConfig(
            @ConfigProperty(name = "tidecheck.datasource.kind", defaultValue = "postgresql") String kind) {
        String normalized = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
        if (!"postgresql".equals(normalized) && !"sqlite".equals(normalized)) {
            throw new IllegalStateException(
                    "Unsupported datasource '" + kind + "'; expected 'postgresql' or 'sqlite'");
        }
        this.kind = normalized;
    }

    public String kind() {
        return kind;
    }

    void validateAtStartup(@Observes StartupEvent event) {
        // Constructor validation runs when Quarkus creates this bean at startup.
    }
}
