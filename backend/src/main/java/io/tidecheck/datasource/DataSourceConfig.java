package io.tidecheck.datasource;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Datasource seam for the MVP. PostgreSQL is the only active kind; SQLite is deferred.
 */
@ApplicationScoped
public class DataSourceConfig {

    private final String kind;

    @Inject
    public DataSourceConfig(
            @ConfigProperty(name = "tidecheck.datasource.kind", defaultValue = "postgresql") String kind) {
        if (!"postgresql".equalsIgnoreCase(kind)) {
            throw new IllegalStateException(
                    "Unsupported datasource '" + kind + "'; SQLite is deferred in the MVP");
        }
        this.kind = kind.toLowerCase(Locale.ROOT);
    }

    public String kind() {
        return kind;
    }

    void validateAtStartup(@Observes StartupEvent event) {
        // Constructor validation runs when Quarkus creates this bean at startup.
    }
}
