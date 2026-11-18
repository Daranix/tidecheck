## Exploration: tidecheck-mvp

### Current State

- **Greenfield confirmed.** Repo root contains only `RFP.txt`, `skills-lock.json`, `.agents/`, `.atl/`, `openspec/`. No source tree, build manifest, CI workflow, test runner, or conventions. Not a git repository. `openspec/specs/` and `openspec/changes/` contain only `.gitkeep`/`archive/`. **No code was invented for this analysis.**
- **Authoritative inputs**: `RFP.txt` (Spanish intent), `openspec/config.yaml`, Engram `#1740` (SDD init), `#1741` (testing capabilities), `#1739` (HarborGuard research).
- **HarborGuard functional reference** (Engram #1739): Next.js 15 + React 19 + Tailwind 4 + Radix + Prisma 6 + PostgreSQL; 6 scanners (Trivy, Grype, Syft, Dockle, OSV, Dive) run as CLI over docker-archive tars; dual model (embedded local sensor **or** distributed AgentJob + S3 agents); ~40 Prisma models with triple persistence (raw JSON + per-scanner tables + normalized findings); CI builds multi-arch on push/tag/PR/schedule, release job only retags `latest` to version. It is a **functional reference only**, not Tidecheck's stack.

**RFP scope to cover (all requested areas):** Dashboard, Images, Vulnerabilities, Repositories, Scheduled Scans; scanners Trivy, Grype, Syft, Dockle; backend Java/GraalVM/Quarkus; frontend Vue + shadcn + Tailwind; SQLite or PostgreSQL; multi-arch Docker (amd64/arm64); GitHub Actions draft release with artifacts on `v*.*.*`; ghcr publish on release; production `docker-compose.example.yml`.

### Affected Areas

All paths below are **PLANNED — none exist today**.

| Planned path | Purpose |
|---|---|
| `backend/pom.xml` | Maven/Quarkus BOM, GraalVM native profile |
| `backend/src/main/java/.../domain/` | Entities: Image, Repository, Scan, Finding, Schedule |
| `backend/src/main/java/.../scanner/` | Scanner SPI + Trivy/Grype/Syft/Dockle adapters |
| `backend/src/main/java/.../scan/` | Scan orchestration, scheduler, job queue |
| `backend/src/main/java/.../api/` | REST resources for the five sidebar areas |
| `backend/src/main/java/.../security/` | Auth for network-exposed dashboard |
| `backend/src/main/resources/application.properties` | Datasource, native, security config |
| `backend/src/main/resources/db/migration/` | Schema migrations |
| `frontend/package.json`, `frontend/vite.config.ts` | Vue 3 + TypeScript + shadcn-vue + Tailwind |
| `frontend/src/views/{Dashboard,Images,Vulnerabilities,Repositories,ScheduledScans}View.vue` | Five sidebar screens |
| `frontend/src/components/ui/` | shadcn-vue primitives |
| `frontend/src/router/index.ts`, `frontend/src/api/client.ts` | Navigation + typed API client |
| `.github/workflows/ci.yml` | PR/push validation build (no push) |
| `.github/workflows/release.yml` | `v*.*.*` to draft release + artifacts |
| `.github/workflows/publish.yml` | release published to multi-arch image to ghcr |
| `docker/` (Dockerfiles), `scanners/{amd64,arm64}/` | Multi-arch images, pinned scanner binaries + checksums |
| `docker-compose.example.yml` | Production compose (app + DB + auth/TLS notes) |
| `backend/src/test/`, `frontend/src/**/*.spec.ts` | Planned tests — runner must be introduced first |

### Approaches

1. **PostgreSQL vs SQLite under GraalVM native + multi-arch**
   - PostgreSQL: pure-Java JDBC driver, first-class Quarkus native support (Agroal/Hibernate), no per-arch native libs, handles concurrent scheduled scans; needs an external service in compose. Effort: Medium.
   - SQLite: zero-service single-node simplicity; but JDBC relies on per-arch native libraries (JNI) that complicate native-image builds and multi-arch packaging, single-writer locking limits concurrent scans, unsafe on network volumes. Effort: Medium (higher risk).

2. **Scanner execution model**
   - Embedded binaries per arch: bundle pinned Trivy/Grype/Syft/Dockle binaries per platform; offline, reproducible, no runtime egress; larger image, 4x2 binaries to manage. Effort: Medium.
   - Sidecar scanner service: clean isolation and independent scaling; extra orchestration/containers. Effort: High.
   - Download-at-runtime: small image, always latest; requires egress, supply-chain/integrity risk, breaks air-gapped, irreproducible. Effort: Low initial / High operational.

3. **Deployment topology**
   - Single container: simplest compose, MVP-appropriate; long scans share the UI process unless isolated internally. Effort: Low.
   - Dashboard + separate worker/sensor: resilient, scalable; more moving parts, needs a queue. Effort: High.
   - HarborGuard-style distributed agents (AgentJob + S3): overkill for MVP. Effort: Very High.

4. **CI release flow**
   - RFP order: tag to draft release + artifacts to publish to build/push ghcr. Guarantees every published release has an image; no image available for pre-release validation. Effort: Medium.
   - HarborGuard inverse: tag to build/push multi-arch to release to retag `latest`. Stronger pre-release validation but contradicts RFP. Effort: Medium.

5. **Data model**
   - Single canonical model: one finding schema + raw report as JSONB/blob artifact; one table family. Effort: Low.
   - HarborGuard triple persistence: raw JSON + per-scanner tables + normalized findings; rich but ~40 models and divergence risk. Effort: High.

6. **Auth for network-exposed dashboard (RFP silent)**
   - No auth, bind localhost: minimal; unsafe if exposed. Effort: Low.
   - Built-in local auth (Quarkus Security): hashed credentials + session/JWT cookie, bootstrap via env; safe default. Effort: Medium.
   - OIDC/SSO: best for teams; external IdP dependency, out of MVP scope. Effort: High.

### Recommendation

- **PostgreSQL** for the MVP (single compose service), with a datasource abstraction so SQLite can be offered later as a single-node dev profile. Rationale: pure-Java driver avoids native-image/JNI per-arch fragility and supports concurrent scheduled scans.
- **Embedded, pinned scanner binaries per arch** behind a `Scanner` SPI, checksum-verified at build time. Rationale: matches the self-contained container + compose deliverable, works offline, reproducible.
- **Single container with an internal async boundary** (Quarkus scheduler + managed executor + DB-backed scan jobs). Rationale: enough for MVP; defer the worker split without painting into a corner. Do not adopt HarborGuard's AgentJob/S3 agents.
- **RFP release order, with HarborGuard's build rigor**: tag workflow creates draft release + source/SBOM artifacts; `release: published` runs a native-runner multi-arch build with push-by-digest, manifest, and cosign/SBOM, tagging version + `latest`. Add a PR/push CI that builds without pushing so defects surface before release.
- **Single normalized `findings` table + raw report artifact**; no per-scanner tables. Rationale: avoids HarborGuard's triple-persistence maintenance cost.
- **Built-in local auth** (hashed password, secure cookie, TLS/reverse-proxy guidance, localhost bind by default in the compose example). Rationale: RFP is silent but the dashboard controls scans; "no auth" is not acceptable for a network-exposed service.
- **Clarifications to resolve in Proposal/Design** (recommended defaults shown): confirm `shadcn-vue` (Vue port) is meant, not React shadcn; confirm image ingestion = registry pull by reference + docker-archive import (no docker socket required).

### Risks

- **AGPL-3.0 copyleft**: deriving code from HarborGuard triggers copyleft obligations; keep reference strictly functional, no copied source.
- **No test runner / conventions**: `strict_tdd: false`; establish Maven/Vitest tooling before TDD can be enabled.
- **GraalVM native-image**: reflection/resource config for scanner adapters and JDBC; per-arch native builds are slow and CI-costly.
- **Scanner binary supply chain**: pin versions + verify checksums; avoid runtime downloads.
- **Auth gap in RFP**: shipping unauthenticated is a real exposure; mitigate as above.
- **Toolchain ambiguity**: "shadcn" in a Vue project must be resolved to `shadcn-vue`.
- **Scope vs review budget**: MVP spans 5 UI areas + 4 scanners + CI; expect chained PRs under the 800-line guard.

### Ready for Proposal

Yes — RFP, config, and the three Engram artifacts give enough to write the proposal. The recommendation above resolves the blocking decisions; the two clarifications (shadcn-vue, image ingestion) and the auth default should be recorded explicitly in the proposal rather than left implicit.
