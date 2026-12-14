package io.tidecheck.datasource;

import io.quarkus.flyway.FlywayConfigurationCustomizer;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.flywaydb.core.api.configuration.FluentConfiguration;

/**
 * Enables Flyway mixed transactional/non-transactional migrations for SQLite.
 *
 * <p>Quarkus Flyway does not expose a {@code quarkus.flyway.mixed} property, while SQLite V4
 * rebuilds {@code scan_jobs} using {@code PRAGMA foreign_keys = off} alongside DDL.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class SqliteFlywayConfigurationCustomizer implements FlywayConfigurationCustomizer {

    private final DataSourceConfig dataSourceConfig;

    @Override
    public void customize(FluentConfiguration configuration) {
        if ("sqlite".equals(dataSourceConfig.kind())) {
            configuration.mixed(true);
        }
    }
}
