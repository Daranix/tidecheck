# Replace finding triage status with ignored flag and notes

Branch: feature/pdf-scan-reports (stacked on the reports feature) · Delivery: ask-on-risk (single PR by default) · Forecast: ~1.5k-2.2k authored lines · Test runners: `mvn -B verify` (backend), `npm run typecheck` + `npm run test:unit` (frontend)

## Specs

S1. The triage status (OPEN/TRIAGED/RESOLVED/IGNORED) of container findings and code analysis findings is removed from the whole application: entities and DB columns and indexes, REST request/response fields and filters, MCP tools and their arguments, frontend types/stores/views/filters/detail, AI chat tool schemas, reports and tests. Job, image and user statuses are unrelated and stay.

S2. Each finding (both kinds) carries `ignored` (boolean, default false) and `note` (optional text, at most 500 characters).

S3. Marking a finding as ignored accepts an optional justification. Both fields are informational: they never gate scans, dashboards or reports.

S4. Existing data is preserved by the migration: rows with status `IGNORED` become `ignored = true`; any other non-`OPEN` status is recorded in the note as `Migrated triage status: <STATUS>`; the old columns and their indexes are dropped.

S5. REST: finding views expose `ignored` and `note` instead of `status`; list endpoints accept an `ignored` filter instead of `status`; `PATCH /api/findings/{id}/triage` and `PATCH /api/code-findings/{id}/triage` accept `{ ignored, note }` where a null note keeps the stored value and a blank note clears it.

S6. MCP: `search_findings` filters by `ignored` instead of status; `triage_finding` takes `ignored` and `note`; the AI chat tool schemas mirror this.

S7. Dashboard and scan overview "open findings" mean findings with `ignored = false`.

S8. Reports: the `STATUS` column is removed from both report templates; an ignored finding shows an informational annotation with its reason, and a note is shown under the finding.

S9. UI: the finding detail sheet offers the ignored toggle and the note editor; the vulnerabilities list filters by ignored; the code findings views match.

S10. Tests: fixtures and assertions updated, plus coverage for the migration mapping and the note/ignored flows in backend unit and integration tests and frontend unit tests.

## Tasks

| ID | Specs | Description | Route | Status |
|----|-------|-------------|-------|--------|
| T1 | S1,S4 | V2 Flyway migrations (postgresql + sqlite) and entity fields (`ignored`, `note`) for both finding kinds. | inline | done (6fcfe99) |
| T2 | S1,S5 | Triage backend: use case, port, adapter, resource and view switch to ignored/note. | inline | done (6fcfe99) |
| T3 | S1,S5 | Code findings backend: service, resource and view switch to ignored/note. | inline | done (6fcfe99) |
| T4 | S1,S6 | MCP tools and the AI chat tool schemas. | inline | done (6fcfe99, 2594332) |
| T5 | S7 | Dashboard and scan overview counts use `ignored = false`. | inline | done (6fcfe99) |
| T6 | S8 | Reports: drop the STATUS column, render ignored reasons and notes. | inline | done (6fcfe99) |
| T7 | S9 | Frontend types, store, detail sheet editor, list filter and i18n. | inline | done (2594332) |
| T8 | S10 | Backend unit/integration and frontend unit tests. | inline | done (6fcfe99, 2594332) |
| T9 | all | Full verification (backend suite + integration test, frontend typecheck/tests/build). | inline | done (see L5) |

## Log

L1 (verbatim user request):
"Acerca de la columna "STATUS" quiero eliminarla no tiene ningun sentido en ninguno de los casos ni en el code analysis ni en el de contenedores, lo que si tiene sentido es dar la opcion de poder agregar notas o marcarlas como "ignorar" algunas vulnerabilidades y que se pueda justificar el motivo (opcional) simplemente a modo informativo"

L2 (verbatim user request):
"La eliminacion de "STATUS" debe ser completa"

L3 (verbatim user request):
"En toda la aplicacion"

L4 decision: "complete" means the finding triage status everywhere in the app, not job/image/user statuses. It is replaced by the `ignored` flag plus an optional `note`; existing statuses are migrated losslessly as described in S4.

L5 (verification evidence, 2026-12-09):
- `backend`: `mvn -B test` -> "Tests run: 234, Failures: 0, Errors: 0, Skipped: 0", BUILD SUCCESS (ArchitectureTest included).
- `backend` integration (SQLite profile classes): `mvn -B test -Pintegration -Dtest=ApiAuthIntegrationTest,ApiCodeAnalysisIntegrationTest,ApiDocsIntegrationTest,ApiMcpIntegrationTest,ApiRegistryIntegrationTest,ApiScanningIntegrationTest,ApiSettingsIntegrationTest,ReportApiIntegrationTest` -> "Tests run: 26, Failures: 0, Errors: 0", BUILD SUCCESS. The SQLite V2 migration is exercised there.
- Not run: `ApiIntegrationTest` and `OidcFlowIntegrationTest`, which use the Postgres profile and need Docker (unavailable here) -> the Postgres V2 migration is written but not executed in this session.
- `frontend`: `npm run typecheck` exit 0; `npx vitest run` -> 36 files / 141 tests passed; `npm run build` -> built in 1.84s.
- Commits: 6fcfe99 (backend), 2594332 (frontend).
