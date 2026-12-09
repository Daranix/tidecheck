# Normalize vulnerability and rule descriptions

Branch: feature/normalized-finding-descriptions · Delivery: ask-on-risk (single PR by default) · Forecast: ~1.2k-1.8k authored lines · Test runners: `mvn -B verify` (backend), `npm run typecheck` + `npm run test:unit` (frontend)

## Specs

S1. `vulnerability_descriptions(vuln_id, scanner, description)` has a composite primary key `(vuln_id, scanner)`: one stored description per scanner and vulnerability. `findings` references it through a composite FK `(vuln_id, scanner)` and no longer stores `detail`.

S2. `code_rules(rule_id, message)` has `rule_id` as primary key. `code_analysis_findings` references it through a FK on `rule_id` and no longer stores `message`.

S3. The migration preserves data: one catalog row per existing `(vuln_id, scanner)` pair and one per `rule_id`, then the old columns are dropped. No conflicting text exists today (verified: 0 pairs and 0 rules with more than one distinct text); null details stay null.

S4. Severity is not normalized: each finding keeps its own severity and scanner evidence. `11` vulnerabilities currently have more than one severity across rows, and normalizing would hide that.

S5. Read models: `FindingView` keeps `detail` (the description of the finding's own scanner) and adds `sources` with every scanner's description for that `vuln_id`. `CodeFindingView` keeps `message`, resolved from `code_rules`.

S6. The SPA shows one description entry per vulnerability that expands to each scanner's description on click (finding detail sheet). PDF reports are not interactive: each finding shows its own scanner's description.

S7. A missing description shows as "no description" for that source; it never borrows another scanner's text (14 pairs have a null detail today).

S8. Keyword search still matches the description text through the catalog join.

S9. The AI finding explanation uses the catalog description of the finding's scanner.

S10. The PDF report adapters resolve descriptions from the catalogs.

S11. Tests cover the migration, catalog resolution through the API (`sources`, search by description, code message), report fixtures and the frontend types.

S12. SQLite enforces foreign keys: every connection enables `foreign_keys=on` through the JDBC URL, and a V4 migration rebuilds `findings` and `code_analysis_findings` (SQLite's documented table-rebuild procedure) to carry the catalog FKs, recreating their indexes.

## Tasks

| ID | Specs | Description | Route | Status |
|----|-------|-------------|-------|--------|
| T1 | S1,S2,S3 | V3 Flyway migrations (postgresql + sqlite), `VulnerabilityDescription` and `CodeRule` entities, drop the old columns from `Finding`/`CodeAnalysisFinding`. | inline | done (c6dea1d) |
| T2 | S1,S5,S8 | Finding read path: query rewrite with the description join (search + page), `sources` bulk resolution in the triage adapter. | inline | done (c6dea1d) |
| T3 | S2,S5 | Code findings read path: message resolved from `code_rules`. | inline | done (c6dea1d) |
| T4 | S9 | AI finding explanation resolves the catalog description. | inline | done (c6dea1d) |
| T5 | S10 | Report adapters resolve descriptions from the catalogs. | inline | done (c6dea1d) |
| T6 | S6,S7 | Frontend types and the expandable per-scanner description block in the finding detail sheet. | inline | done (09f856c) |
| T7 | S11 | Backend unit/integration and frontend unit tests. | inline | done (c6dea1d, 09f856c) |
| T8 | all | Full verification (backend suite + SQLite integration tests, frontend typecheck/tests/build). | inline | done (see L7) |
| T9 | S12 | SQLite `foreign_keys=on` in the JDBC URLs and the V4 table rebuild with the catalog FKs and recreated indexes. | inline | done (see L9) |
| T10 | S12 | Test that the pragma is on, the constraint is present and a violating insert is rejected. | inline | done (see L9) |

## Log

L1 (verbatim user request):
"Se podria normalizar campos como el rule_id y vuln_id para evitar guardar por duplicado descripciones por ejemplo? tiene sentido ? puede causar algun problema ?"

L2 (verbatim user answer):
"consistencia"

L3 (verbatim user answers, round 2):
"Q1: a
Q2: Almacenar descripciones de ambos, se muestra una unica entrada por ID de vulnerabilidad, si varios escaneres tienen una descripcion distinta para una misma vulnerabilidad, al hacer click se muestra de cada escaner su descripcion correspondiente, (es decir la PK esta compuesta tmabien por el identificador del escaner, grype, trivy etc.)
Q3: Q2 creo que responde a esto
Q4: no se normaliza
Q5: si"

L4 (verbatim user answers, round 3):
"Q6: a
Q7: a
Q8: FK compuesta
Q9: si recomendacion"

L5: facts measured in the local SQLite database before deciding:
- `raw_report` is ~1.1 MB of the ~1.9 MB database; finding details are ~119 KB and code messages ~17 KB, so normalization is a consistency decision, not a storage one.
- 211 container findings, 164 distinct `vuln_id`, 165 distinct details, 0 details shared across different scanners.
- 44 code findings, 6 distinct `(rule_id, message)` pairs.
- 0 `(scanner, vuln_id)` pairs with conflicting details and 0 rules with conflicting messages: the migration needs no tie-break.
- 14 `(scanner, vuln_id)` pairs have a null detail; 11 vulns have more than one severity; 15 vulns come from more than one scanner.

L6: with Q6(a), the "single entry per vulnerability" applies to the description display (finding detail sheet), not to the findings list: pagination, filters and sorting keep their current row-based shape. Q9's aggregated ignored badges only apply where a vulnerability-level block exists; the finding list keeps per-row ignored state.

L7 (verification evidence, 2026-12-09):
- `backend`: `mvn -B test` -> "Tests run: 237, Failures: 0, Errors: 0, Skipped: 0", BUILD SUCCESS.
- `backend` integration (SQLite profile classes): the 8-class subset -> "Tests run: 26, Failures: 0, Errors: 0", BUILD SUCCESS. The V3 SQLite migration runs there; the API now asserts `sources`, `detail`, search by description text and the code rule message.
- Not run: the Postgres-profile integration classes (`ApiIntegrationTest`, `OidcFlowIntegrationTest`) need Docker, so the Postgres V3 migration (catalog tables, composite FK) is written but not executed in this session.
- `frontend`: `npm run typecheck` exit 0; `npx vitest run` -> 36 files / 141 tests passed; `npm run build` -> built in 1.49s.
- Commits: c6dea1d (backend), 09f856c (frontend).

L8 (verbatim user request):
"Pues hazlo activa el pragma y reconstruye las tablas"

L8 decision: the pragma is enabled per connection through the JDBC URL (`foreign_keys=on`, in the `%sqlite` runtime URL and the SQLite test URL), and V4 rebuilds the two finding tables because SQLite cannot add a constraint with `ALTER TABLE`. The rebuild runs inside Flyway's transaction with enforcement already on; the data is consistent (the V3 catalogs were backfilled from these rows), so the copy cannot violate the FK. `PRAGMA foreign_keys` is a no-op inside a transaction, which is why the pragma is not toggled in the migration.

L9 (verification, 2026-12-09):
- `mvn -B test` -> 237 tests, BUILD SUCCESS (V4 applies in the schema migration test).
- `mvn -B test -Pintegration -Dtest=ApiScanningIntegrationTest` -> 7 tests passed, including the new assertion: `pragma foreign_keys` is 1, the rebuilt `findings` schema contains the composite FK, and an insert with an unknown `(vuln_id, scanner)` is rejected.
- The 8-class SQLite integration subset had passed with V4 before the new assertion (26 tests).
