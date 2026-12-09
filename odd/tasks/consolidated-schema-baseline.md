# Consolidate the schema into a single baseline per dialect

Branch: feature/normalized-finding-descriptions · Delivery: ask-on-risk (single PR by default) · Forecast: ~500 authored lines · Test runners: `mvn -B test`, SQLite integration classes with `mvn -B test -Pintegration -Dtest=...`

## Specs

S1. Each dialect keeps a single Flyway migration file (`postgresql/V1__schema.sql`, `sqlite/V1__schema.sql`) that creates the final schema; the V2, V3 and V4 files are removed.

S2. The baseline reproduces exactly the schema reached by applying every migration: same tables, columns, constraints, defaults, foreign keys and indexes.

S3. The local databases are wiped (`backend/tidecheck.db` and the test database) so the next start recreates them from the baseline. Any deployed database must be recreated too: Flyway validates the baseline checksum and the stored history no longer matches this file.

S4. SQLite keeps foreign key enforcement (`foreign_keys=on` through the JDBC URL) and the baseline declares the catalog FKs inline. PostgreSQL keeps the Quartz tables; SQLite does not (Quartz runs in RAM there).

S5. Verification: the SQLite schema migration unit test executes the baseline, the full unit suite passes and the SQLite integration classes run on a fresh database.

## Tasks

| ID | Specs | Description | Route | Status |
|----|-------|-------------|-------|--------|
| T1 | S1,S2,S4 | Consolidate the PostgreSQL baseline (V1 + V2 + V3). | inline | done (see L2) |
| T2 | S1,S2,S4 | Consolidate the SQLite baseline (V1 + V2 + V3 + V4) from the live final schema. | inline | done (see L2) |
| T3 | S3 | Remove the old migration files and wipe the local databases. | inline | done (see L2) |
| T4 | S5 | Verification. | inline | done (see L2) |
| T5 | all | ODD document and commit. | inline | done (see L2) |

## Log

L1 (verbatim user request):
"Limpia toda la DB y mergea todas las migraciones a un unico fichero"

L2 (verification evidence, 2026-12-09):
- The SQLite baseline was written from the final schema of a database migrated through V4; the PostgreSQL baseline is V1 with the V2/V3 changes applied in place (status/detail/message columns dropped, `ignored`/`note` added, the two catalogs and their FKs declared inline, the stale indexes removed).
- `mvn -B clean` was required first: `target/classes` still held the deleted V2-V4 resources and Flyway tried to apply them on top of the new baseline.
- SQLite integration classes on a fresh database: "Tests run: 27, Failures: 0, Errors: 0", BUILD SUCCESS.
- `mvn -B test`: "Tests run: 237, Failures: 0, Errors: 0", BUILD SUCCESS (includes `SqliteSchemaMigrationTest`, which executes the consolidated baseline statement by statement).
- Not executed: the PostgreSQL baseline (no Docker in this session).
- Wiped: `backend/tidecheck.db` and `backend/target/tidecheck-test.db`. `backend/scan-logs` (208 files) was left untouched.
