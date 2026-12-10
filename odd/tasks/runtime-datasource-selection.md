# Runtime datasource selection for multiple database kinds (spike)

Branch: spike/runtime-datasource-selection (local, not merged) · Delivery: n/a · Test runner: `mvn -B test -Pintegration -Dtest=RuntimeDatasourceSpikeTest`

## Question

Can one Quarkus build carry two datasources (PostgreSQL + SQLite) and select one at runtime by environment variable, keeping Hibernate ORM, Panache and Flyway working, so only one binary is needed?

## What the documentation says

- The datasource guide documents runtime selection across named datasources with different db-kinds (`quarkus.datasource."pg".active=true`), explicitly for "select one datasource from a predefined set at runtime".
- From the extension code (3.40.1.2): `DataSourceBuildTimeConfig` holds `dbKind`, `DataSourceJdbcBuildTimeConfig` holds `driver`, while `DataSourceRuntimeConfig` holds `active`, `username`, `password` and `DataSourceJdbcRuntimeConfig` holds `url`.

## Experiment

A `@QuarkusTest` profile (`SpikeProfile`) declared two named datasources - SQLite (`db-kind=other`, driver `org.sqlite.JDBC`, active) and PostgreSQL (`db-kind=postgresql`, inactive) - left the default datasource without a URL (inactive) and produced the active one as the default `DataSource` bean (`ActiveDataSourceProducer`). The test simply runs `Image.count()`.

## Results

1. Without `@Alternative`/`@Priority` the build fails:
   `AmbiguousResolutionException: Ambiguous dependencies for type javax.sql.DataSource and qualifiers [@Default]`
   The inactive default datasource bean still exists and collides with the producer.
2. With `@Alternative @Priority(1)` the build passes, but the application fails to start:
   `ConfigurationException: Unable to find datasource '<default>' for persistence unit '<default>': Bean is not active: SYNTHETIC bean [class=io.agroal.api.AgroalDataSource, ...]`
   Hibernate ORM resolves the datasource by its configured name at startup; it does not consume a produced `DataSource` bean.
3. Flyway was never reached. Its `locations` are build-time as well (seen in a runtime log of the packaged app).

## Conclusion

Runtime datasource selection works for a consumer that injects the datasource through CDI, not for Hibernate's persistence-unit binding, which is fixed at build time. Avoiding two binaries would require two persistence units with separate entity sets (Panache binds to the default one) and a Flyway strategy per dialect - a rewrite of the persistence layer, not a configuration change.

Recommendation: keep one build per database inside the image (or one image tag per database). The spike branch holds the code for reference.
