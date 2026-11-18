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
| `TIDECHECK_BACKEND_IMAGE` | `tidecheck-backend:local` | Built backend image name in Compose. |
| `TIDECHECK_FRONTEND_IMAGE` | `tidecheck-frontend:local` | Built frontend image name in Compose. |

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

Compose binds only to `127.0.0.1:8080` (backend) and `127.0.0.1:3000:8080` (frontend). Put a TLS-terminating reverse proxy in front and set:

```env
TIDECHECK_SECURE_COOKIE=true
```

The frontend proxies `/api/` to `http://backend:8080` inside the Compose network. With an external proxy in front of the frontend, forward the original scheme so the backend sees `X-Forwarded-Proto: https`.

## Database and backups

Flyway owns the schema (`backend/src/main/resources/db/migration`) and Hibernate only validates it. Take backups before upgrades:

```bash
docker compose exec -T db pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB" > tidecheck-backup.sql
```

## Rollback

Flyway migrations are forward-only; there are no down migrations. To roll back a release:

1. Stop the stack: `docker compose down`.
2. Restore the database from the backup taken before the failed upgrade.
3. Pin the previous image tags (or digests) via `TIDECHECK_BACKEND_IMAGE` and `TIDECHECK_FRONTEND_IMAGE`, or check out the previous release tag and rebuild.
4. Start the stack: `docker compose up -d`.
5. Verify `curl -fsS http://localhost:8080/q/health/ready` and sign in through the frontend.

Never remove a migration file from a released schema history; add a new corrective migration instead.

## Verification without Docker

```bash
sh -n scanners/download.sh
DEST=$(mktemp -d) && sh scanners/download.sh amd64 "$DEST"
docker compose -f docker-compose.example.yml config --quiet
```

`docker compose config` parses the file without contacting the daemon; building images and running Dev Services require a working Docker daemon (CI provides one).
