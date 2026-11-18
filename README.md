# Tidecheck

Container CVE analysis for registry images and docker-archive imports. Tidecheck runs Trivy, Grype, Syft and Dockle against an image, normalizes their findings into one model, and keeps the raw scanner reports as a job artifact.

- **Backend**: Quarkus 3.40 on Java 21 (native GraalVM/Mandrel build, JVM fallback), PostgreSQL via Flyway.
- **Frontend**: Vue 3 (`<script setup>`), Vue Router, Pinia, Tailwind 4, shadcn-vue components.
- **Packaging**: JVM and native images for `linux/amd64` and `linux/arm64`; no Docker socket and no scanner downloads at runtime.
- **Areas**: Dashboard, Images, Vulnerabilities, Repositories, Scheduled Scans.
- **Registries**: Docker Hub, GHCR, GitLab, Gitea/Forgejo, generic OCI, Nexus3, Azure Container Registry and Google Artifact Registry, each with its own validation adapter (local checks only; no network calls during validation).

See [docs/configuration.md](docs/configuration.md) for environment variables, TLS and rollback, and [docs/license.md](docs/license.md) for provenance.

## Repository layout

```
backend/                     Quarkus application, Flyway migrations, auth
frontend/                    Vue 3 SPA and its container image
docker/Dockerfile             JVM backend image (multi-stage, pinned bases)
docker/Dockerfile.native      Native backend image (Mandrel, pinned bases)
scanners/                     Pinned scanner versions and SHA-256 checksums
docker-compose.example.yml    Local/production-style stack
tools/HashPassword.java       PBKDF2 bootstrap password generator
openspec/changes/tidecheck-mvp/  SDD proposal, specs, design and tasks
.github/workflows/            CI, draft release and publish pipelines
```

## Makefile quick start

`make help` lists every target. The first invocation generates local secrets in `.env` (Compose) and `backend/.env` (Quarkus dev mode), both gitignored, and prints the bootstrap admin password once.

```bash
make check          # verify Java, Maven, Node, npm and Docker
make setup          # generate secrets and install frontend dependencies
make dev            # API + SPA with hot reload; Docker provides Dev Services
make up             # or build and start the full stack at http://localhost:3000
make test           # backend tests + frontend typecheck and unit tests
make build          # Quarkus package + Vite build
make down           # stop the stack, keep the database volume
```

On Windows, `make dev` opens one terminal per service. Rotate local secrets with `make secrets-force`. Nothing in the Makefile pushes images or contacts registries.

## Local development

Generate the bootstrap secrets first:

```bash
java tools/HashPassword.java 'choose-a-password'
openssl rand -hex 32
```

Backend:

```bash
cd backend
export TIDECHECK_ADMIN_PASSWORD_HASH='pbkdf2$...'
export TIDECHECK_SESSION_SECRET='<32 random bytes>'
export DATABASE_URL=jdbc:postgresql://localhost:5432/tidecheck
export POSTGRES_USER=tidecheck
export POSTGRES_PASSWORD=tidecheck
mvn quarkus:dev
```

The API listens on `http://localhost:8080`; readiness is exposed at `/q/health/ready`.

Frontend:

```bash
cd frontend
npm ci
npm run dev
```

Vite proxies `/api` to `http://localhost:8080`. Sign in with the bootstrap admin credentials.

## Tests

```bash
cd backend
mvn verify                  # 68 unit tests, JaCoCo, Quarkus augmentation
mvn verify -Pintegration    # adds 6 @QuarkusTest scenarios via Dev Services (needs Docker)

cd frontend
npm run build               # vue-tsc + Vite
npm run test:unit           # Vitest with coverage gates
npm run test:e2e            # Playwright (install Chromium once with npx playwright install chromium)
npm audit --audit-level=high
```

The integration profile uses Testcontainers/Dev Services and cannot run without a Docker daemon. Playwright stubs `/api/**`, so E2E runs without a backend or database.

## Production stack

```bash
cp docker-compose.example.yml docker-compose.yml
# Set POSTGRES_PASSWORD, TIDECHECK_ADMIN_PASSWORD_HASH and TIDECHECK_SESSION_SECRET
docker compose up -d --build
```

The stack binds the frontend and backend to `127.0.0.1` only. Terminate TLS at a reverse proxy and set `TIDECHECK_SECURE_COOKIE=true` before exposing it. See [docs/configuration.md](docs/configuration.md#tls).

## Releases

1. Push a `v*.*.*` tag. `.github/workflows/release.yml` creates a **draft** release with source, JVM backend, frontend tarballs and a CycloneDX SBOM.
2. Publish that draft. `.github/workflows/publish.yml` builds native amd64/arm64 images, pushes them by digest, creates multi-arch manifests (`<version>` and `latest`), signs digests with cosign, attests SBOMs and publishes to `ghcr.io`.
3. Normal CI builds images with `push: false`; only a published release can push.

All workflow actions are SHA-pinned, jobs declare least-privilege `permissions:`, and event data reaches shell scripts only through `env:` (never interpolated into `run:`).

## Status

All five work units of `openspec/changes/tidecheck-mvp/tasks.md` are implemented. SQLite remains deferred behind `tidecheck.datasource.kind`; PostgreSQL is the MVP datasource.
