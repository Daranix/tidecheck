# Design: Tidecheck MVP — Container CVE Analysis

All paths **PLANNED** (greenfield). HarborGuard: reference only; no copied code (AGPL-3.0); verify license before reuse.

## Technical Approach

Quarkus 3.x LTS (Java 21), GraalVM native + JVM fallback. Vue 3 `<script setup>` SPA with Pinia, vue-router, Vitest, shadcn-vue/Tailwind; five sidebar areas. PostgreSQL via Agroal/Panache behind a datasource abstraction; SQLite deferred. Single container, DB-backed async jobs; pinned per-arch binaries behind `Scanner` SPI emit one findings model + raw artifact. RFP release order with HarborGuard multi-arch rigor. Nine specs: dashboard-overview, image-management, scanner-orchestration, vulnerability-triage, repository-connections, scheduled-scans, local-auth, multiarch-packaging, release-pipeline.

## Architecture Decisions

| Option | Tradeoff | Decision | Rationale |
|---|---|---|---|
| **GraalVM native + JVM fallback** (vs native-only/JVM-only) | two build paths | ✅ | RFP target; fallback when native fails |
| **PostgreSQL + datasource abstraction** (vs SQLite, per-scanner stores) | external DB | ✅ | pure-Java, native-safe; SQLite deferred |
| **Single container + DB-backed async jobs** (vs worker split, agents/S3) | scans share process | ✅ | MVP-simple, resumable; defer worker split |
| **Pinned per-arch binaries behind Scanner SPI** (vs sidecar, runtime download) | 4×2 binaries | ✅ | offline, no socket, checksums at build |
| **One `findings` table + raw artifact** (vs per-scanner tables) | less per-scanner depth | ✅ | single canonical model; no divergence drift |
| **Vue 3 + Pinia + vue-router + Vitest + shadcn-vue** (vs React shadcn) | new toolchain | ✅ | RFP Vue; "shadcn" means shadcn-vue |
| **Local auth + localhost bind** (vs none, OIDC) | credential upkeep | ✅ | scans privileged; deny anonymous; TLS notes |
| **RFP release order + HarborGuard multi-arch rigor** (vs inverse retag, single-arch) | no pre-release image | ✅ | tag→draft+artifacts; publish→native amd64/arm64, push-by-digest, manifest, cosign/SBOM, ghcr; CI build-only |

## Data Flow

```
Vue SPA --HTTP+session--> REST --enqueue--> scan_jobs(DB)
                                              |
                                        scheduler/executor
                                              |
                                         Scanner SPI
                                    Trivy|Grype|Syft|Dockle
                                              |
                             Finding(row) + raw report(artifact)
                                              |
Vue SPA <--GET /api/dashboard,vulnerabilities-- REST <-- findings+jobs+DB
```

```
PR/push -> ci.yml (build+test, no push)
tag v*.*.* -> release.yml (draft + source/SBOM artifacts)
published -> publish.yml -> native amd64/arm64 -> push-by-digest
   -> manifest(version+latest) -> cosign+SBOM -> ghcr
```

## File Changes

| File (all PLANNED) | Action | Purpose |
|---|---|---|
| `backend/pom.xml`, `backend/src/main/resources/application.properties` | Create | Quarkus BOM, native/JVM, config |
| `backend/src/main/java/io/tidecheck/domain/`, `backend/src/main/resources/db/migration/` | Create | Entities, schema + indexes |
| `backend/src/main/java/io/tidecheck/api/`, `.../security/` | Create | REST + local auth |
| `backend/src/main/java/io/tidecheck/scanner/`, `.../scan/` | Create | SPI + 4 adapters, jobs/scheduler |
| `frontend/package.json`, `frontend/vite.config.ts`, `frontend/components.json`, `frontend/src/components/ui/` | Create | Vue 3 + TS + shadcn-vue/Tailwind |
| `frontend/src/views/*View.vue` | Create | Five views |
| `frontend/src/router/index.ts`, `frontend/src/api/client.ts`, `frontend/src/stores/` | Create | Router, typed client, Pinia |
| `.github/workflows/{ci,release,publish}.yml` | Create | Validate, draft, ghcr push |
| `docker/Dockerfile.*`, `scanners/{amd64,arm64}/` | Create | Images, pinned binaries |
| `docker-compose.example.yml` | Create | App+DB, localhost bind, TLS notes |
| `backend/src/test/`, `frontend/src/**/*.spec.ts` | Create | Tests after runners |

## Interfaces / Contracts

All under `/api`, session required:

| Area | Endpoints |
|---|---|
| Dashboard | `GET /dashboard` |
| Images | `GET,POST /images`; `GET,DELETE /images/{id}`; `POST /images/pull\|import` |
| Vulnerabilities | `GET /findings?severity&status`; `PATCH /findings/{id}/status` |
| Repositories | `GET,POST /repositories`; `PUT,DELETE /repositories/{id}`; `POST /repositories/{id}/validate` (no secret returned) |
| Scheduled Scans | `GET,POST /schedules`; `PUT,DELETE /schedules/{id}`; `GET /schedules/{id}/runs`; `POST /scans` |
| Auth | `POST /auth/login`, `/auth/logout`; `GET /auth/me` |

```java
interface Scanner {
  String name();                       // trivy|grype|syft|dockle
  ScanReport scan(ScanTarget target);  // no docker socket
}
record ScanTarget(String imageRef, Path archive) {}
record NormalizedFinding(String scanner, String vulnId, Severity severity,
                         String component, String version, String detail) {}
record ScanReport(List<NormalizedFinding> findings, byte[] rawReport) {}
```

## Testing Strategy

| Layer | What | Approach |
|---|---|---|
| Unit | Adapter parsing, triage, cron, hashing | JUnit 5 + Mockito; native-safe mocks |
| Integration | REST+DB, job lifecycle, partial failure | `@QuarkusTest`, Dev Services, REST Assured |
| Frontend unit | Views, stores, guards, client | Vitest + Vue Test Utils |
| E2E | Five views, CRUD, cron, auth deny, compose | Playwright |

`strict_tdd: false`: no runner detected. Add Maven/JUnit 5 + Vitest/Playwright + coverage tooling first, then TDD.

## Migration / Rollout

No data migration (greenfield). Phases: (1) tooling, schema, auth, compose; (2) backend images→scanners/jobs→findings→repositories→schedules; (3) five views; (4) multi-arch images + compose example; (5) release workflows last. Chained PRs under 800 lines. Rollback: pre-release delete trees/workflows; post-release revert tag/workflows, repoint `latest`, delete bad tag, restore DB.

## Open Questions

- [ ] GraalVM version and per-arch base digests?
- [ ] Scanner versions and checksum sources?
- [ ] Key source for stored credentials?
- [ ] TLS: compose sidecar or external proxy?
