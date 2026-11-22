# Tasks: Tidecheck MVP — Container CVE Analysis

## Review Workload Forecast

| Field | Value |
|---|---|
| Estimated changed lines | 2,500–4,000 |
| 400-line budget risk | High |
| 800-line budget risk | Medium |
| Chained PRs recommended | Yes |
| Suggested split | PR1→main; PR2→PR1; PR3→PR2; PR4→PR3; PR5→PR4 |
| Delivery strategy | auto-chain |
| Chain strategy | stacked-to-main |

Decision needed before apply: No
Chained PRs recommended: Yes
Chain strategy: stacked-to-main
400-line budget risk: High
800-line budget risk: Medium

Project budget 800 lines overrides skill default 400; both recorded for literal guard matching. `auto-forecast` mapped to auto-chain; stacked-to-main chosen because each phase is an independent vertical slice on a greenfield repo.

### Suggested Work Units

| Unit | Scope | Base | Verify |
|---|---|---|---|
| 1 | Foundation | main | build + migration |
| 2 | Core scanners/jobs | PR 1 | job lifecycle |
| 3 | REST/Vue/packaging/CI | PR 2 | endpoints + compose |
| 4 | Tests | PR 3 | spec scenarios |
| 5 | Docs/cleanup | PR 4 | clean tree |

## Phase 1: Foundation

- [x] 1.1 `backend/pom.xml`, `backend/src/main/resources/application.properties`: Quarkus 3.x/Java 21, JUnit 5, JaCoCo, native+JVM.
- [x] 1.2 `frontend/package.json`, `frontend/vite.config.ts`, `frontend/components.json`: Vitest, Playwright, coverage, shadcn-vue.
- [x] 1.3 `backend/src/main/resources/db/migration/V1__schema.sql`: schema/indexes: images, repositories, scan_jobs, findings, schedules.
- [x] 1.4 `backend/src/main/java/io/tidecheck/domain/{Image,Repository,ScanJob,Finding,Schedule}.java`: entities.
- [x] 1.5 `backend/src/main/java/io/tidecheck/datasource/DataSourceConfig.java`: Agroal/Panache PostgreSQL; SQLite deferred.
- [x] 1.6 `backend/src/main/java/io/tidecheck/security/{AuthService,SessionFilter}.java`: hashed credentials, secure session.
- [x] 1.7 `docker-compose.example.yml`: app + DB, localhost bind, TLS.

## Phase 2: Core

- [x] 2.1 `backend/src/main/java/io/tidecheck/repository/RepositoryService.java`: CRUD; encrypted secrets never returned.
- [x] 2.2 `backend/src/main/java/io/tidecheck/image/ImageService.java`: reference pull + archive import; no docker socket.
- [x] 2.3 `backend/src/main/java/io/tidecheck/scanner/{Scanner,ScanTarget,ScanReport,NormalizedFinding,Severity,ScannerRegistry}.java`: SPI.
- [x] 2.4 `backend/src/main/java/io/tidecheck/scanner/{Trivy,Grype,Syft,Dockle}Adapter.java`: pinned binaries at build time (task 3.4); no runtime download.
- [x] 2.5 `backend/src/main/java/io/tidecheck/scan/{ScanJobService,ScanExecutor}.java`: DB async jobs; one findings model + raw artifact.
- [x] 2.6 `backend/src/main/java/io/tidecheck/triage/TriageService.java`: severity/status filter, mutable status.
- [x] 2.7 `backend/src/main/java/io/tidecheck/scan/ScanScheduler.java`: cron validation, triggers, run history.

## Phase 3: Integration / Wiring

- [x] 3.1 `backend/src/main/java/io/tidecheck/api/{Dashboard,Image,Finding,Repository,Schedule,Auth}Resource.java`: five areas + auth, session-only.
- [x] 3.2 `frontend/src/router/{index,guard}.ts`, `frontend/src/api/client.ts`, `frontend/src/stores/{auth,images,findings,repositories,schedules}.ts`: guard, client, Pinia.
- [x] 3.3 `frontend/src/views/{Dashboard,Images,Vulnerabilities,Repositories,ScheduledScans}View.vue`, `frontend/src/components/ui/`: KPIs, activity, five sidebar areas.
- [x] 3.4 `docker/Dockerfile`, `docker/Dockerfile.native`, `scanners/{amd64,arm64}/`: amd64/arm64, pinned; finalize compose.
- [x] 3.5 `.github/workflows/{ci,release,publish}.yml`: build-only CI, `v*.*.*` draft+artifacts, ghcr multi-arch manifest.

## Phase 4: Testing

- [x] 4.1 `backend/src/test/java/io/tidecheck/{scanner,triage,scan,image}/`: JUnit 5 parsing, triage, cron, hashing, unreachable source.
- [x] 4.2 `@QuarkusTest` in `backend/src/test/java/io/tidecheck/api/`: invalid credentials, "malformed cron", "anonymous request denied", session cookie; scanner-failure and unreachable-source paths covered by unit tests.
- [x] 4.3 `frontend/tests/unit/*.spec.ts`: Vitest views/stores/client/guard; "empty dashboard", populated dashboard.
- [x] 4.4 Playwright E2E: five-view CRUD, cron history, "anonymous request denied"; compose config validated in CI, non-release builds push nothing.
- [x] 4.5 Coverage: JaCoCo + Vitest in `.github/workflows/ci.yml`, with regression thresholds.

### Verification notes

- `@QuarkusTest` scenarios are tagged `integration` and run only with `mvn verify -Pintegration` (Dev Services needs Docker). Default `mvn verify` runs 68 unit tests locally; the integration profile adds 6 API tests.
- Playwright E2E stubs `/api/**`, so it runs without the backend or a database; `docker compose config --quiet` is validated separately in CI.
- The integration profile was validated locally once Docker was available; image builds and `docker compose up` are still verified only in CI.

## Phase 5: Cleanup / Docs

- [x] 5.1 `README.md`, `docs/configuration.md`: env, scanners, TLS, rollback.
- [x] 5.2 `docs/license.md`: HarborGuard AGPL-3.0 functional reference only; no copied code.
- [x] 5.3 Remove scaffolding; verify workflow pins, least privilege.

### Cleanup verification

- Removed the unused `backend/Dockerfile`; `docker/Dockerfile` and `docker/Dockerfile.native` are the only backend image definitions.
- All `uses:` entries in `.github/workflows/*.yml` are full SHA pins with version comments.
- Every workflow declares default `permissions:`, with only the required scopes added per job.
- Event data is passed to scripts through `env:`; no `${{ }}` appears in a `run:` body.
- Workflow and Compose YAML parse cleanly; `docker compose config --quiet` succeeds with required variables set.
