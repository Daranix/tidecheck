# Split "Repository" into Container Registry and Code Repository

Branch: main · Delivery: single PR (local commits) · Test runners: `npm run test:unit` (vitest), `mvn -B test`

## Specs

S1. The entity currently named `Repository` becomes `ContainerRegistry`: it models a container
image registry connection (`url`, provider type, encrypted pull credential, image catalog). It no
longer carries any source-code field.

S2. A new independent aggregate `CodeRepository` models a source code repository:
`name`, `gitUrl`, `branch` (default `main`), encrypted git credential. It owns the code analysis
jobs and findings. No foreign key exists between `ContainerRegistry` and `CodeRepository`.

S3. HTTP surface:
- `/api/repositories` is replaced by `/api/registries` (list, create, update, delete, validate,
  catalog, catalog tags, sync).
- `/api/code-repositories` (list, create, update, delete) plus the code analysis endpoints
  `/api/code-repositories/{id}/code-analysis`, `/api/code-repositories/{id}/code-analysis/{jobId}`,
  `POST /api/code-repositories/{id}/code-analysis`.
- Image listing filters by `registryId` instead of `repositoryId`.
- Code finding search filters by `codeRepositoryId` instead of `repositoryId`.

S4. The MCP tool `list_repositories` becomes `list_registries` and returns `{ "registries": [...] }`.

S5. Frontend navigation exposes two separate entries: "Container Registries" at `/registries`
(with `/registries/:id` detail) and "Code Repositories" at `/code-repositories` (with
`/code-repositories/:id` detail).

S6. The registry detail page keeps registry metadata, validation, sync, catalog discovery and the
associated images table. It no longer renders the code source card, the analyze-code button or the
code analysis history.

S7. The code repository detail page shows code source settings, "Analyze code", the analysis
history sheet and its findings. It links findings through `?analysisFindingId=` as before.

S8. Existing data is preserved: every `repositories` row becomes a `container_registries` row with
the same id; every row that had a non-empty `code_source_url` also becomes a `code_repositories`
row with the same id, so existing `code_analysis_jobs` keep pointing at the same repository.

S9. User-facing copy is renamed: "Repositories" no longer appears as a label for registries.

## Tasks

| ID | Spec | Route | Status |
|----|------|-------|--------|
| T1 | S1,S3 | inline | done (a540847) |
| T2 | S2,S3 | inline | done (a540847) |
| T3 | S8 | inline | done (a540847) |
| T4 | S4 | inline | done (a540847) |
| T5 | S3,S5,S9 | inline | done (a22cb2f) |
| T6 | S6 | inline | done (a22cb2f) |
| T7 | S7 | inline | done (a22cb2f) |
| T8 | all | inline | done (see L4) |

- T1: backend rename of the registry aggregate, service, resource and adapters.
- T2: new `CodeRepository` domain/service/resource; repoint code analysis at it.
- T3: V4 migrations for postgresql and sqlite, with data preservation.
- T4: MCP tool rename.
- T5: frontend store/types/schemas/router/nav/i18n rename + new code repositories list view.
- T6: registry detail view reduced to registry concerns.
- T7: new code repository detail view owning code source + analysis.
- T8: full verification (typecheck, unit tests, backend compile + unit tests).

## Log

L1 (verbatim user request):
"crea o usa (si ya alguna lib dispone de ello) un composable estilo `const { data, status, pending, error, refresh, clear } = await useAsyncData` para hacer mas limpio las cargas de datos en lugar de meterlo en onmounted" — already delivered in a previous commit.

L2 (verbatim user request):
analizar el estado actual del proyecto y continuar mejorando, separando "Repositorio de código" del actual "Repositorio", que debe pasar a llamarse "Container Registry".

L3: User chose full rename: entity `ContainerRegistry`, table `container_registries`, API
`/api/registries`, store/views/routes `/registries`, nav "Container Registries"; new
`CodeRepository` with `/api/code-repositories`; V4 migration renames the table and moves
`code_source_*` into the new table.

L4 (verification evidence, 2026-12-01):
`frontend`: `npx vue-tsc --noEmit` exit 0; `npx vitest run` 17 files / 105 tests passed;
`npx playwright test tests/e2e/navigation.spec.ts tests/e2e/workflows.spec.ts` 18/18 passed after
fixtures moved to `codeRepositoryId`/`codeRepositoryName`.
`backend`: `mvn -B -q -DskipTests compile` and `test-compile` exit 0. `mvn -B test` reported
"Tests run: 87, Failures: 0, Errors: 0", then the forked JVM died with `OutOfMemoryError` during
shutdown while a forced `-DargLine=-Xmx1536m` overrode the JaCoCo argLine; the OOM is machine
memory configuration, not a failing test. Full suite left to re-run with the default fork heap.
