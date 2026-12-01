# Tidecheck

Container CVE analysis for registry images and docker-archive imports. Tidecheck runs Trivy, Grype, Syft and Dockle against an image, normalizes their findings into one model, and keeps the raw scanner reports as a job artifact.

- **Backend**: Quarkus 3.40 on Java 21 bytecode / Java 25 LTS runtime (native GraalVM/Mandrel build, JVM fallback), PostgreSQL via Flyway.
- **Frontend**: Vue 3 (`<script setup>`), TypeScript, Vue Router 5, Pinia 4, `@vueuse/core` (`useAsyncState` / `useAsyncData`), Tailwind CSS 4, `shadcn-vue`, `vee-validate` + Zod v4, `date-fns` v4, and `vue-i18n`.
- **Packaging**: Unified single container image bundling the Vue SPA inside Quarkus (`META-INF/resources`), the backend runtime, and pinned `linux/amd64` / `linux/arm64` scanners on port `8080`; no Docker socket and no scanner downloads at runtime.
- **Areas**: Dashboard, Images, Vulnerabilities, Container Registries, Code Repositories, Scheduled Scans, AI Chat (visible when an AI provider is configured in Settings), Settings, Users (admin), and Account.
- **Access control & SSO**: Role-based local accounts (`ADMIN` / `MEMBER`), self-service password rotation at `/account`, admin account lifecycle management at `/users`, and optional single-provider OpenID Connect (OIDC) SSO via `TIDECHECK_OIDC_*` (`<base>/api/auth/oidc/callback`).
- **Settings & AI assistance**: Database-backed settings (`app_settings`) managed by administrators at `/settings` (default scanners, AI provider mode `none` | `builtin` | `openai-compatible`, pinned model, and write-only server-side API key). AI Chat stays hidden from navigation until a provider is configured in Settings, and findings expose streaming advisory AI explanations in Vulnerabilities and Image Detail when enabled.
- **Container registries**: Docker Hub, GHCR, GitLab, Gitea/Forgejo, generic OCI, Nexus3, Azure Container Registry and Google Artifact Registry, each with its own validation adapter (local checks only; no network calls during validation).
- **Code repositories**: Code repositories are a separate concept from container registries. Each one stores a Git URL and branch, and queues Semgrep analysis from its own detail page. Findings and job history are kept separate from container-image findings; Git credentials are encrypted at rest and write-only.

See [docs/configuration.md](docs/configuration.md) for environment variables, repository code-analysis setup and limits, roles, SSO, persisted settings, TLS and rollback, and [docs/license.md](docs/license.md) for provenance.

## Repository layout

```
backend/                     Quarkus application, Flyway migrations, auth, SPA filter
frontend/                    Vue 3 SPA (bundled into backend during container build)
docker/Dockerfile             Unified JVM image (Vue SPA + Quarkus + scanners, pinned bases)
docker/Dockerfile.native      Unified native image (Vue SPA + Mandrel + scanners, pinned bases)
scanners/                     Pinned scanner versions and SHA-256 checksums
docker-compose.example.yml    Local/production-style stack (PostgreSQL + unified Tidecheck)
tools/HashPassword.java       Standalone PBKDF2 hash generator (not used by the bootstrap flow)
openspec/changes/             SDD proposals, specs, designs and tasks
.github/workflows/            CI, draft release and publish pipelines
```

## Makefile quick start

`make help` lists every target. The first invocation generates local secrets in `.env` (Compose) and `backend/.env` (Quarkus dev mode), both gitignored, and prints the bootstrap admin password once.

```bash
make check          # verify Java, Maven, Node, npm and Docker
make setup          # generate secrets and install frontend dependencies
make dev            # API + SPA with hot reload; Docker provides Dev Services
make up             # or build and start the unified stack at http://localhost:8080
make test           # backend tests + frontend typecheck and unit tests
make build          # Quarkus package + Vite build
make build-image    # build the unified JVM container image
make down           # stop the stack, keep the database volume
```

On Windows, `make dev` opens one terminal per service. Rotate local secrets with `make secrets-force`. Nothing in the Makefile pushes images or contacts registries.

## Local development

Generate the session secret first:

```bash
openssl rand -hex 32
```

Backend:

```bash
cd backend
export TIDECHECK_ADMIN_PASSWORD='choose-a-password'
export TIDECHECK_SESSION_SECRET='<32 random bytes>'
export DATABASE_URL=jdbc:postgresql://localhost:5432/tidecheck
export POSTGRES_USER=tidecheck
export POSTGRES_PASSWORD=tidecheck
mvn quarkus:dev
```

The bootstrap password is hashed on first start and ignored once the operator exists. `make dev` generates it for you and prints it once.

The API and bundled SPA listener runs on `http://localhost:8080`; readiness is exposed at `/q/health/ready`.

Frontend (with hot reload during development):

```bash
cd frontend
npm ci
npm run dev
```

Vite serves the dev UI on `http://localhost:5173` and proxies `/api` to `http://localhost:8080`. Sign in with the bootstrap admin credentials.

## Tests

```bash
cd backend
mvn -B verify                  # unit tests, JaCoCo, Quarkus augmentation
mvn -B verify -Pintegration    # adds @QuarkusTest scenarios via Dev Services (needs Docker)

cd frontend
npm run typecheck              # vue-tsc --noEmit
npm run build                  # vue-tsc + Vite
npm run test:unit              # Vitest with coverage
npm run test:e2e               # Playwright (install Chromium once with npx playwright install chromium)
npm audit --audit-level=high
```

The integration profile uses Testcontainers/Dev Services and cannot run without a Docker daemon. Playwright stubs `/api/**`, so E2E runs without a backend or database.

## Production stack

```bash
cp docker-compose.example.yml docker-compose.yml
# Set POSTGRES_PASSWORD, TIDECHECK_ADMIN_PASSWORD and TIDECHECK_SESSION_SECRET
docker compose up -d --build
```

The stack binds Tidecheck to `127.0.0.1:8080` only. Terminate TLS at a reverse proxy and set `TIDECHECK_SECURE_COOKIE=true` before exposing it. See [docs/configuration.md](docs/configuration.md#tls).

To enable single-provider OpenID Connect SSO, configure the `TIDECHECK_OIDC_*` variables shown in `docker-compose.example.yml` and register `<base>/api/auth/oidc/callback` at your provider. Application settings (default scanners and AI provider configuration) are managed by administrators in `/settings` and persisted in PostgreSQL/SQLite (`app_settings`), not in browser storage.

## Releases

1. Push a `v*.*.*` tag. `.github/workflows/release.yml` builds the Vue SPA into `backend/src/main/resources/META-INF/resources`, packages Quarkus, and creates a **draft** release with source, unified JVM (`tidecheck-jvm-*.tar.gz`), and a CycloneDX SBOM.
2. Publish that draft. `.github/workflows/publish.yml` builds unified native amd64/arm64 images, pushes them by digest, creates multi-arch manifests (`<version>` and `latest`), signs digests with cosign, attests the SBOM and publishes `ghcr.io/<owner>/tidecheck`.
3. Normal CI builds the unified image with `push: false`; only a published release can push.

All workflow actions are SHA-pinned, jobs declare least-privilege `permissions:`, and event data reaches shell scripts only through `env:` (never interpolated into `run:`).

## Status

`openspec/changes/tidecheck-mvp` and `openspec/changes/image-scan-visibility` form the implemented core platform with unified single-container packaging, while `openspec/changes/user-accounts-and-sso` and `openspec/changes/ai-provider-settings` cover operator roles, self-service passwords, OIDC SSO, centralized Settings, AI Chat gating, and per-finding AI explanations. PostgreSQL is the supported production datasource; SQLite is available for single-node local usage via `QUARKUS_PROFILE=sqlite` or `TIDECHECK_DATASOURCE_KIND=sqlite`.
