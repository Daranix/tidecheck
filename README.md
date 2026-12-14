<div align="center">

<img src="frontend/public/favicon.svg" width="96" height="96" alt="Tidecheck logo" />

<h1>Tidecheck</h1>

<p><strong>Container CVE analysis, normalized.</strong><br/>
Run Trivy, Grype, Syft and Dockle against an image, get one finding model and the raw reports as a job artifact.</p>

<p>
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white" />
  <img alt="Quarkus 3.40" src="https://img.shields.io/badge/Quarkus-3.40-4695EB?logo=quarkus&logoColor=white" />
  <img alt="Vue 3" src="https://img.shields.io/badge/Vue-3-4FC08D?logo=vue.js&logoColor=white" />
  <img alt="TypeScript" src="https://img.shields.io/badge/TypeScript-strict-3178C6?logo=typescript&logoColor=white" />
  <img alt="Docker multi-arch" src="https://img.shields.io/badge/Docker-amd64%20%7C%20arm64-2496ED?logo=docker&logoColor=white" />
  <img alt="PostgreSQL" src="https://img.shields.io/badge/PostgreSQL-supported-4169E1?logo=postgresql&logoColor=white" />
  <img alt="SQLite" src="https://img.shields.io/badge/SQLite-single--node-003B57?logo=sqlite&logoColor=white" />
  <img alt="License MIT" src="https://img.shields.io/badge/License-MIT-yellow.svg" />
</p>

</div>

---

Tidecheck is a self-hosted container security console. It scans registry images and
`docker-archive` imports, normalizes every scanner into a single vulnerability model, and
keeps the raw reports for audit. It also analyzes code repositories with Semgrep and exposes
everything through a REST API, a Streamable HTTP **MCP** server, and a Vue SPA.

## 🏆 SubQ Contextmaxxing Competition

This repository is an entry for [The Contextmaxxing Competition](https://subq.ai/contextmax) run by Subquadratic.

### Optional by design, built for 4M-token repository context

Tidecheck's core security console (Trivy, Grype, Syft, Dockle, Semgrep, PDF reports, scheduling, and the 25-tool MCP server) runs **100% offline with AI disabled (`mode = none`) by default** and has **no vendor lock-in** — any OpenAI-compatible endpoint works. When enabled, Tidecheck puts SubQ Savant's 4-million-token context window to work in **one single request with 0 chunks and 0 RAG**:

- **Whole-Repo AI Deep Audit (`POST /api/code-repositories/{id}/ai-audit` & `AI Deep Audit` tab):** checks out the target Git repository, skips lockfiles/minified noise, prioritizes Semgrep-flagged files, optionally joins a linked container image's Syft SBOM and active CVEs, and streams the entire codebase into **one request** to Savant (`16 MiB` proxy body limit, `PT10M` streaming timeout, `12M`-char default context budget). Live telemetry displays exact `1 request · 0 chunks · 0 RAG` counters, files sent, and prompt tokens.
- **1-click SubQ Savant preset (`Settings → AI Provider`):** click **Use SubQ Savant (4M context)** to pre-fill `https://api.subq.ai/v1` and `subq-savant-latest`, paste a SubQ API key, and keep full freedom to switch endpoints or disable AI at any time.
- **25-tool Streamable HTTP MCP server (`/api/mcp`):** includes `list_code_repositories` and `get_code_repository_context` alongside container scan, log, SBOM inventory, and triage tools so external Savant agents can inspect full repositories and image CVEs in one call.

### How SubQ Savant in OpenCode built Tidecheck (transparent history)

Tidecheck started as an initial MVP scaffold on **Nov 18, 2026** (57 commits). From **Dec 2, 2026** onward, the codebase evolved across **194+ commits touching 607 files (+34,710 / -11,550 lines)** using `subq-savant-latest` in OpenCode across **36 sessions (4,010 turns)** — including **731 single-request turns over 1M tokens** (peaking at **1.62M tokens in one context window**, ~190.2M fresh input tokens and ~1.77B cache reads). Those whole-codebase passes drove the hexagonal vertical-slice refactor, branded HTML-to-PDF reports, 25-tool MCP observability, SQL counter integrity, and non-blocking scan executor resilience.

### Try it with SubQ Savant in 3 steps

1. Start Tidecheck (`docker compose up -d` or `make dev`) and open `Settings → AI Provider`.
2. Click **Use SubQ Savant (4M context)**, paste your SubQ API key, and save (all core features continue working offline if you leave AI disabled).
3. Register any Git repository under **Code Repositories** (including Tidecheck itself) and open the **AI Deep Audit** tab to stream a single-request cross-file security audit and diff patch plan.

## ✨ Highlights

| | |
|---|---|
| 🛡️ **Multi-scanner** | Trivy, Grype, Syft and Dockle in one normalized finding model |
| 🐳 **Registry-aware** | Docker Hub, GHCR, GitLab, Gitea/Forgejo, generic OCI, Nexus3, ACR and GAR |
| 🔐 **Scoped access** | JWT access/refresh cookies, PAT-style API keys with scopes, `@RequiresRole` / `@RequiresScope` gates |
| 🤖 **MCP server** | 25 declarative tools for external agents and the in-app AI Chat |
| 🧠 **AI assistance** | Optional OpenAI-compatible provider for chat, per-finding explanations, and whole-repo deep audits |
| 🗓️ **Scheduling** | UTC cron scans with a clustered Quartz store |
| 📦 **Two deliveries** | One nginx + Quarkus container, or a standalone binary with the SPA embedded |
| 🧱 **Hexagonal slices** | `feature/<context>/{domain,application,ports,adapters}` enforced by ArchUnit |

## 🏗️ Architecture

```mermaid
flowchart LR
    B["Browser / MCP client"] --> N["nginx :8080<br/>SPA + reverse proxy"]
    N --> Q["Quarkus backend<br/>127.0.0.1:8081"]
    Q --> DB[("PostgreSQL<br/>or SQLite")]
    Q --> S["Trivy · Grype<br/>Syft · Dockle"]
    Q --> R["Registry / skopeo<br/>(Docker CLI fallback)"]
    Q --> G["Git + Semgrep"]
```

In the container image, nginx serves the SPA and proxies `/api` and `/q` to the backend. With
the `standalone` profile there is no nginx: the backend serves the embedded SPA itself.

## 📚 Table of contents

- [SubQ Contextmaxxing Competition](#-subq-contextmaxxing-competition)
- [Quick start](#-quick-start)
  - [Docker](#docker)
  - [Standalone binary](#standalone-binary)
- [Build from source](#-build-from-source)
- [Requirements](#-requirements)
- [Connecting to PostgreSQL](#-connecting-to-postgresql)
- [Areas](#-areas)
- [Configuration](#-configuration)
- [Repository layout](#-repository-layout)
- [Development](#-development)
- [Tests](#-tests)
- [Production stack](#-production-stack)
- [Releases](#-releases)
- [Status](#-status)

## 🚀 Quick start

### Docker

Run the published image with the example stack (SQLite, no external database):

```bash
cp docker-compose.example.yml docker-compose.yml
export TIDECHECK_SESSION_SECRET="$(openssl rand -hex 32)"
export TIDECHECK_ADMIN_USERNAME=admin
export TIDECHECK_ADMIN_PASSWORD='<strong admin password>'
export TIDECHECK_IMAGE='ghcr.io/daranix/tidecheck:latest'
docker compose up -d --no-build
```

Or run the image directly, keeping the database in a named volume:

```bash
docker run -d --name tidecheck -p 8080:8080 \
  -e QUARKUS_PROFILE=sqlite \
  -e TIDECHECK_SQLITE_PATH=/data/tidecheck.db \
  -e TIDECHECK_SESSION_SECRET='<32+ random bytes>' \
  -e TIDECHECK_ADMIN_PASSWORD='<admin password>' \
  -v tidecheck-data:/data \
  ghcr.io/daranix/tidecheck:latest
```

Open <http://localhost:8080>. nginx serves the SPA and proxies `/api/` and `/q/` to the
backend inside the container.

### Standalone binary

Download the JVM distribution from the Releases page, extract it and run it (SQLite by default):

```bash
tar -xzf tidecheck-jvm-<version>.tar.gz
cd tidecheck-jvm-<version>
export TIDECHECK_SESSION_SECRET="$(openssl rand -hex 32)"
export TIDECHECK_ADMIN_PASSWORD='<admin password>'
QUARKUS_PROFILE=sqlite TIDECHECK_SQLITE_PATH=tidecheck.db java -jar quarkus-run.jar
```

Open <http://localhost:8080>; the SPA is embedded in the binary. To use PostgreSQL instead,
see [Connecting to PostgreSQL](#-connecting-to-postgresql).

> [!NOTE]
> The standalone binary is self-contained for the web UI and the database drivers, but
> scanners, the registry fetcher, git and Semgrep are still external processes. See
> [Requirements](#-requirements).

## 🔨 Build from source

```bash
# SPA
cd frontend
npm ci
npm run build

# Backend with the SPA embedded (standalone), or the API-only server
cd ../backend
mvn -Pstandalone package      # embeds frontend/dist into the backend
mvn package                   # API only; serve the SPA separately

# Container image (nginx + backend + scanners)
cd ..
docker build -f docker/Dockerfile -t tidecheck:local .
```

<details>
<summary><strong>Native executable</strong></summary>

```bash
cd backend
mvn -Pstandalone -Pnative package
```

The `native` profile uses a container build, so the result is a **Linux** executable.
A Windows `.exe` must be built on Windows with GraalVM and the MSVC toolchain (run it from
a shell with `vcvars64.bat` loaded):

```powershell
mvn -Pstandalone -Pnative package -Dquarkus.native.container-build=false `
  "-Dquarkus.native.additional-build-args=-H:Optimize=1"
```

`-H:Optimize=1` works around a GraalVM 25 compiler crash
(`PointerEqualsNode.findSynonym ... "forX" is null`) during interprocedural escape
analysis. The executable inherits the datasource of the build profile: the default
(`prod`) build talks to PostgreSQL, so build with `-Dquarkus.profile=sqlite` for a local
SQLite binary. Scanners, the registry fetcher, git and Semgrep remain external tools.

</details>

## 🧰 Requirements

### Every platform

| Need | Detail |
|---|---|
| Docker path | Docker Engine with Compose v2 (`docker compose`); Docker Desktop covers Windows and macOS |
| Standalone JVM | Java 25+ (`maven.compiler.release=25`) |
| Native standalone | The executable for your OS/arch; Windows needs GraalVM + MSVC build tools |
| Database | SQLite by default (single node); PostgreSQL for multi-node/production ([details](#-connecting-to-postgresql)) |
| Optional tools | `trivy`, `grype`, `syft`, `dockle` (scanning), `skopeo` or Docker CLI (registry fetch), `git` (code repositories), `semgrep` (code analysis) |

The optional tools are already inside the Docker image; they only matter for a standalone run.

### Per OS

| OS | Notes |
|---|---|
| **Linux** | Everything is native: `skopeo`, `git`, scanner binaries, Semgrep via `pipx`. The native container build and the image are built here. |
| **macOS** | Docker Desktop or Colima for containers. Homebrew for tooling (`skopeo`, `git`, scanners, `semgrep`). Apple Silicon runs the `linux/arm64` image. |
| **Windows** | Docker Desktop with WSL2 is the recommended path. `skopeo` has **no native Windows build**: Tidecheck falls back to `docker manifest inspect` automatically, or use WSL. Scanner binaries ship for Windows; Git for Windows provides `git`; Semgrep is best under WSL. A native `.exe` must be built on Windows. |

## 🔌 Connecting to PostgreSQL

SQLite is the default for the example stack and the standalone quick start. Use PostgreSQL
for several nodes, a shared database, or production.

### Standalone

```bash
export DATABASE_URL='jdbc:postgresql://localhost:5432/tidecheck'
export POSTGRES_USER=tidecheck
export POSTGRES_PASSWORD='<database password>'
# Do not set QUARKUS_PROFILE=sqlite
java -jar quarkus-run.jar
```

### Docker Compose

Add a database service and point Tidecheck at it, removing `QUARKUS_PROFILE: sqlite`:

```yaml
services:
  db:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: tidecheck
      POSTGRES_USER: tidecheck
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:?POSTGRES_PASSWORD is required}
    volumes:
      - db-data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U tidecheck -d tidecheck"]
      interval: 10s
      timeout: 5s
      retries: 10

  tidecheck:
    depends_on:
      db:
        condition: service_healthy
    environment:
      DATABASE_URL: jdbc:postgresql://db:5432/tidecheck
      POSTGRES_USER: tidecheck
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:?POSTGRES_PASSWORD is required}

volumes:
  db-data:
```

On PostgreSQL Tidecheck uses the Quartz JDBC clustered store, so several replicas can share
the scheduler; on SQLite Quartz runs in memory and is single node.

## 🗺️ Areas

| Area | What it does |
|---|---|
| **Dashboard** | Active images, open findings by severity, 24h scans, precomputed chart series |
| **Images** | Tracked image inventory, OCI archive import, per-image scan history |
| **Vulnerabilities** | Normalized finding search, triage status, AI explanation |
| **Reports** | On-demand PDF executive, technical or combined report for any scan job, rendered in-process from editable HTML templates |
| **Container Registries** | Provider connections, validation, catalog discovery |
| **Code Repositories** | Git-backed Semgrep analysis, file and finding views |
| **Scheduled Scans** | UTC cron schedules and their runs |
| **AI Chat** | Natural-language scan and schedule actions over MCP (shown when a provider is configured) |
| **Settings** | Default scanners and AI provider configuration (admin) |
| **Users / Account** | Admin lifecycle management, self-service profile, password and active sessions |

## ⚙️ Configuration

Environment variables, roles, SSO, persisted settings, TLS and rollback live in
[docs/configuration.md](docs/configuration.md). Provenance is documented in
[docs/license.md](docs/license.md).

> [!IMPORTANT]
> The stack binds to `127.0.0.1:8080` by default. Terminate TLS at a reverse proxy and set
> `TIDECHECK_SECURE_COOKIE=true` before exposing it.

## 🗂️ Repository layout

```
backend/                     Quarkus application, Flyway migrations, auth, MCP server
frontend/                    Vue 3 SPA (nginx in the image, embedded in standalone builds)
docker/Dockerfile            JVM image (nginx + Quarkus + scanners, pinned bases)
docker/Dockerfile.native     Native image (nginx + Mandrel binary + scanners, pinned bases)
docker/nginx.conf            SPA serving and /api, /q reverse proxy
docker/entrypoint.sh         Starts nginx and the application in one container
scanners/                    Pinned scanner versions and SHA-256 checksums
docker-compose.example.yml   Local/production-style stack (PostgreSQL + Tidecheck)
tools/HashPassword.java      Standalone PBKDF2 hash generator (not used by the bootstrap flow)
openspec/changes/            SDD proposals, specs, designs and tasks
.github/workflows/           CI, draft release and publish pipelines
```

## 💻 Development

`make help` lists every target. The first invocation generates local secrets in `.env`
(Compose) and `backend/.env` (Quarkus dev mode), both gitignored, and prints the bootstrap
admin password once.

```bash
make check          # verify Java, Maven, Node, npm and Docker
make setup          # generate secrets and install frontend dependencies
make dev            # API + SPA with hot reload; Docker provides Dev Services
make up             # build and start the unified stack at http://localhost:8080
make test           # backend tests + frontend typecheck and unit tests
make build          # Quarkus package + Vite build
make build-image    # build the unified JVM container image
make down           # stop the stack, keep the database volume
```

On Windows, `make dev` opens one terminal per service. Rotate local secrets with
`make secrets-force`.

Manual setup:

```bash
# Backend
cd backend
export TIDECHECK_ADMIN_PASSWORD='choose-a-password'
export TIDECHECK_SESSION_SECRET='<32 random bytes>'
export DATABASE_URL=jdbc:postgresql://localhost:5432/tidecheck
export POSTGRES_USER=tidecheck
export POSTGRES_PASSWORD=tidecheck
mvn quarkus:dev

# Frontend (hot reload)
cd frontend
npm ci
npm run dev
```

The API listens on `http://localhost:8080` (`/q/health/ready` for readiness). Vite serves the
dev UI on `http://localhost:5173` and proxies `/api` and `/q` to the backend.

## ✅ Tests

```bash
cd backend
mvn -B verify                  # unit tests, JaCoCo, Quarkus augmentation
mvn -B verify -Pintegration    # adds @QuarkusTest scenarios via Testcontainers (needs Docker)

cd frontend
npm run typecheck              # vue-tsc --noEmit
npm run build                  # vue-tsc + Vite
npm run test:unit              # Vitest with coverage
npm run test:e2e               # Playwright (install Chromium once)
npm audit --audit-level=high
```

> [!NOTE]
> The integration profile uses Testcontainers/Dev Services and needs a Docker daemon.
> Playwright stubs `/api/**`, so E2E runs without a backend or database.

## 🐳 Production stack

The example Compose stack runs on SQLite for a single node:

```bash
cp docker-compose.example.yml docker-compose.yml
# Set TIDECHECK_SESSION_SECRET and TIDECHECK_ADMIN_PASSWORD
docker compose up -d --build
```

For production with PostgreSQL (multi-node, shared database), follow
[Connecting to PostgreSQL](#-connecting-to-postgresql) and terminate TLS at a reverse proxy,
setting `TIDECHECK_SECURE_COOKIE=true` before exposing it. See
[docs/configuration.md](docs/configuration.md#tls).

To enable single-provider OpenID Connect SSO, configure the `TIDECHECK_OIDC_*` variables
shown in `docker-compose.example.yml` and register `<base>/api/auth/oidc/callback` at your
provider.

## 📦 Releases

1. Push a `v*.*.*` tag. `.github/workflows/release.yml` builds the Vite SPA, packages
   Quarkus, and creates a **draft** release with source, unified JVM
   (`tidecheck-jvm-*.tar.gz`), and a CycloneDX SBOM.
2. Publish that draft. `.github/workflows/publish.yml` builds unified native amd64/arm64
   images, pushes them by digest, creates multi-arch manifests (`<version>` and `latest`),
   signs digests with cosign, attests the SBOM and publishes `ghcr.io/daranix/tidecheck`.
3. Normal CI builds the unified image with `push: false`; only a published release can push.

All workflow actions are SHA-pinned, jobs declare least-privilege `permissions:`, and event
data reaches shell scripts only through `env:` (never interpolated into `run:`).

## 📈 Status

`openspec/changes/tidecheck-mvp` and `openspec/changes/image-scan-visibility` form the
implemented core platform with single-container packaging. `openspec/changes/user-accounts-and-sso`
and `openspec/changes/ai-provider-settings` cover operator roles, self-service passwords,
OIDC SSO, centralized Settings, AI Chat gating, and per-finding AI explanations. PostgreSQL is
the supported production datasource; SQLite is available for single-node local usage via
`QUARKUS_PROFILE=sqlite`.
