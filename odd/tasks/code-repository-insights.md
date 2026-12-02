# Code repository insights

Objective: make the code repository section self-explanatory — inventory of the analysed source, file listing, inline scan history, and vulnerability counts in the list.
Branch: `main` · Delivery: local commits per work unit · Runner: `mvn -B test`, `npx vitest run`, `npx playwright test`

## Specs

- **S1** The code repository list shows how many vulnerabilities each repository has from its latest completed analysis, and `–` when no analysis is available.
- **S2** Opening a code repository shows a summary of the code that exists: file count, line count, and the language breakdown.
- **S3** The detail page lists the analysed files with language, line count, and findings per file.
- **S4** The detail page lists the analyses (scans) inline, so the history sheet is not required to see them.
- **S5** A scan row still opens the findings for that analysis.
- **S6** The container registry list no longer has a "Credentials" column.
- **S7** Inventory is bounded: known text extensions only, dependency/build directories skipped, at most 5000 files, and the UI states when the listing was truncated.
- **S8** An analysis that cannot read part of the tree still completes; inventory failures never fail the job.
- **S9** E2E tests locate elements by identifier (`data-testid`), not by visible text or role.

## Tasks

- T1 backend inventory + persistence + summary endpoint (S2, S3, S7, S8) — done
- T2 detail page: summary, languages, files, inline scans (S2, S3, S4, S5) — done
- T3 list vulnerabilities column + registry credentials removal (S1, S6) — done
- T4 docs + tests, including `data-testid` selectors in e2e (S1–S9) — in progress

## Verification

- `npx vue-tsc --noEmit` (frontend): clean.
- `npx vitest run`: 119 tests in 20 files, all passing (includes `analysis-insights.spec.ts` and the updated `views.spec.ts`).
- `npx playwright test`: 19 e2e tests, all passing (navigation + workflows).
- `mvn -B test -Djacoco.skip=true -DargLine=-Xmx4g`: 178 tests, 1 failure in `RoleGateTest`
  (pre-existing: it expects a `Map` but `AuthResource` returns the `LoginView` record; neither file is
  part of this change). `ScanExecutorTest` used to OOM the fork because its mock returned a job
  forever while `ScanExecutor.processQueuedJobs()` loops until `claimQueued` is empty; the mock now
  returns the job once and then an empty list.

## Log

- L1 (user): "Podriamos hacer mejoras en el apartado de Code Repository? a nivel UI/UX Ahora mismo no cuadra mucho el diseño del flujo basicamente al acceder a un code repository deberia haber un resumen del codigo que existe, listado de ficheros y listar los escaneos no tener que abrirlo desde "Code analysis history" tambien en el listado de code repository ver cuantas vulnerabilidades tiene (el reporte) si es que esta disponible sino mostrar un "-" en Container Registry me sobra la columna "Credentials""
- L2 (user): "En relacion a los test e2e, utilizar identificadores o data-testid para obtener los elementos evitar cosas como getByText o getByRole"
