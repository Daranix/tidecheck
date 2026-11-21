# Configuration

## Required secrets

| Variable | Purpose |
|---|---|
| `POSTGRES_PASSWORD` | Database password for the Compose stack. |
| `TIDECHECK_ADMIN_PASSWORD_HASH` | Bootstrap admin password hash, generated with `java tools/HashPassword.java '<password>'`. Format: `pbkdf2$210000$<base64 salt>$<base64 hash>`. |
| `TIDECHECK_SESSION_SECRET` | At least 32 random bytes; signs sessions and derives the credential encryption key. |

There is no default admin password. The application fails to start when these values are missing.

## Optional variables

| Variable | Default | Purpose |
|---|---|---|
| `POSTGRES_DB` | `tidecheck` | Database name. |
| `POSTGRES_USER` | `tidecheck` | Database user. |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/tidecheck` | JDBC URL. |
| `TIDECHECK_ADMIN_USERNAME` | `admin` | Bootstrap admin username. |
| `TIDECHECK_SESSION_TTL` | `PT12H` | Session lifetime (ISO-8601 duration). |
| `TIDECHECK_SECURE_COOKIE` | `false` | Set to `true` when served over HTTPS. |
| `TIDECHECK_CREDENTIALS_KEY` | derived from `TIDECHECK_SESSION_SECRET` | Override the AES key used for stored registry credentials. |
| `TIDECHECK_DATASOURCE_KIND` | `postgresql` | Datasource selector; SQLite is deferred, so any other value is unsupported in the MVP. |
| `TIDECHECK_SCANNERS_ROOT` | `/opt/tidecheck/scanners` | Root of the pinned per-architecture scanner binaries. |
| `TIDECHECK_SCANNER_ARCH` | `amd64` | Scanner architecture subdirectory; the images set this from `TARGETARCH`. |
| `TIDECHECK_IMAGE_FETCHER` | `skopeo` | Executable used to inspect registry references and archives. |
| `TIDECHECK_IMAGE` | `tidecheck:local` | Unified Tidecheck container image (UI + API + scanners) in Compose. |
| `TIDECHECK_SCHEDULER_INTERVAL` | `30s` | How often the queued-scan dispatcher runs (ISO-8601 or `30s` style duration). |
| `TIDECHECK_SCHEDULER_RECONCILE_INTERVAL` | `5m` | How often Quartz triggers are re-aligned with the `schedules` table. |
| `TIDECHECK_SCHEDULER_CHECKIN_INTERVAL` | `15000` | Quartz cluster check-in interval in milliseconds. |
| `TIDECHECK_SCHEDULER_INSTANCE_ID` | `AUTO` | Quartz node identity; `AUTO` derives a unique id per node. |

## Scheduling

Scheduled scans run on Quartz. The `schedules` table is the source of truth; Quartz only holds the triggers.

- **PostgreSQL** (default): Quartz uses its JDBC job store (`jdbc-cmt`) with the cluster manager enabled, so every node shares the `QRTZ_*` tables and each trigger fires on exactly one node. Start several nodes against the same database behind your proxy; Flyway creates the `QRTZ_*` tables.
- **SQLite**: a local file cannot be shared, so Quartz runs with an in-memory store and without clustering. All triggers are rebuilt from the `schedules` table at startup, so a restart reschedules everything correctly. Only run one node per SQLite file.

Every change made through the API is applied to Quartz after the database transaction commits, and a periodic reconciler (`TIDECHECK_SCHEDULER_RECONCILE_INTERVAL`) removes triggers whose schedule was deleted out of band (for example by an image cascade delete) and fails scans abandoned by a node that stopped checking in. `scan_jobs.worker_id` records which node claimed a running scan: a node only fails scans it owned itself on restart, or scans owned by nodes that stopped checking in, never a live peer's scan.

## Registry providers

Repositories are typed as one of `DOCKER_HUB`, `GHCR`, `GITLAB`, `GITEA`, `GENERIC`, `NEXUS3`, `AZURE` or `GAR`. `GET /api/repositories/types` returns the supported list and the UI renders it from that endpoint with translated labels.

Each type has a `RegistryAdapter` that validates the URL host/path and the credential shape locally:

| Type | Expected URL | Credential |
|---|---|---|
| `DOCKER_HUB` | `docker.io`, `index.docker.io` or `registry-1.docker.io` | `username:token` |
| `GHCR` | `ghcr.io` | token |
| `GITLAB` | `registry.gitlab.com` or `registry.<host>.gitlab.com` | token/JWT |
| `GITEA` | any HTTP(S) host (self-hosted) | token |
| `GENERIC` | any OCI-compatible HTTP(S) host | token (optional) |
| `NEXUS3` | path containing `/repository/` | `username:token` |
| `AZURE` | `*.azurecr.io` | token/service principal |
| `GAR` | `*-docker.pkg.dev` | JWT |

Validation never contacts the registry and never returns the stored secret; only a fingerprint is exposed. Credentials remain AES-GCM encrypted at rest.

## Scanners

`scanners/versions.env` pins Trivy `0.76.2`, Grype `0.122.1`, Syft `1.57.2` and Dockle `0.4.15`. `scanners/checksums-sha256.txt` contains the upstream SHA-256 values. `scanners/download.sh` downloads and verifies the archives at **image build time**; the runtime never downloads scanners and needs no Docker socket. Both `amd64` and `arm64` variants are installed in the corresponding image architecture.

The Go scanner binaries are static ELF executables, so the same pinned set serves the Alpine (JVM) and UBI9 minimal (native) runtimes. `skopeo` and `curl` come from each runtime's package manager.

## TLS

Compose binds the unified Tidecheck service (serving both `/api/*` and the Vue SPA) only to `127.0.0.1:8080`. Put a TLS-terminating reverse proxy in front, forward the original scheme (`X-Forwarded-Proto: https`) so Quarkus sees HTTPS requests, and set:

```env
TIDECHECK_SECURE_COOKIE=true
```

## Database and backups

Flyway owns the schema (`backend/src/main/resources/db/migration`) and Hibernate only validates it. Take backups before upgrades:

```bash
docker compose exec -T db pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB" > tidecheck-backup.sql
```

## Rollback

Flyway migrations are forward-only; there are no down migrations. To roll back a release:

1. Stop the stack: `docker compose down`.
2. Restore the database from the backup taken before the failed upgrade.
3. Pin the previous image tag (or digest) via `TIDECHECK_IMAGE`, or check out the previous release tag and rebuild.
4. Start the stack: `docker compose up -d`.
5. Verify `curl -fsS http://127.0.0.1:8080/q/health/ready` and sign in through `http://127.0.0.1:8080`.

Never remove a migration file from a released schema history; add a new corrective migration instead.

## Verification without Docker

```bash
sh -n scanners/download.sh
DEST=$(mktemp -d) && sh scanners/download.sh amd64 "$DEST"
docker compose -f docker-compose.example.yml config --quiet
```

`docker compose config` parses the file without contacting the daemon; building images and running Dev Services require a working Docker daemon (CI provides one).
