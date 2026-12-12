# Configuration

## Required secrets

| Variable | Purpose |
|---|---|
| `POSTGRES_PASSWORD` | Database password for the Compose stack. |
| `TIDECHECK_ADMIN_PASSWORD` | Bootstrap admin password. The seeder hashes it with PBKDF2 and only uses it when the account does not exist yet, so changing it later has no effect on an existing operator. Defaults to `admin`; change it after the first sign-in. |
| `TIDECHECK_SESSION_SECRET` | At least 32 random bytes; signs sessions and derives the credential encryption key. Required: the application fails to start when it is missing or shorter than 32 bytes. |

`make secrets` generates all three into `.env` (Compose) and `backend/.env` (dev mode). The bootstrap password is a plain environment value, never a pre-computed hash: generate one with `openssl rand -base64 24` if the built-in default is not acceptable.

## Optional variables

| Variable | Default | Purpose |
|---|---|---|
| `POSTGRES_DB` | `tidecheck` | Database name. |
| `POSTGRES_USER` | `tidecheck` | Database user. |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/tidecheck` | JDBC URL. |
| `TIDECHECK_ADMIN_USERNAME` | `admin` | Bootstrap admin username. |
| `TIDECHECK_SESSION_TTL` | `PT12H` | Session lifetime (ISO-8601 duration). |
| `TIDECHECK_SECURE_COOKIE` | `false` | Set to `true` when served over HTTPS. |
| `TIDECHECK_HTTP_REQUIRE_LOCALHOST` | `false` | Re-enables Quarkus Host header validation. It is off by default because the container binds the API to loopback behind nginx, which would otherwise reject every external host name with 400; the reverse proxy owns the Host header. Set to `true` only if you terminate requests on localhost. |
| `TIDECHECK_BASE_PATH` | `/` | Subpath the SPA is mounted under (for example `/tidecheck/`); the reverse proxy strips the prefix. |
| `TIDECHECK_CREDENTIALS_KEY` | derived from `TIDECHECK_SESSION_SECRET` | Override the AES key used for stored registry credentials. |
| `TIDECHECK_DATASOURCE_KIND` | `postgresql` | Datasource selector: `postgresql` for the supported production store, `sqlite` for a single-node file database (activated by the `sqlite` profile, used by dev mode). |
| `TIDECHECK_SCANNERS_ROOT` | `/opt/tidecheck/scanners` | Root of the pinned per-architecture scanner binaries. |
| `TIDECHECK_SCANNER_ARCH` | `amd64` | Scanner architecture subdirectory; the images set this from `TARGETARCH`. |
| `TIDECHECK_IMAGE_FETCHER` | `skopeo` | Executable used to inspect registry references and archives. |
| `TIDECHECK_IMAGE` | `tidecheck:local` | Unified Tidecheck container image (UI + API + scanners) in Compose. |
| `TIDECHECK_SCHEDULER_INTERVAL` | `30s` | How often the queued-scan dispatcher runs (ISO-8601 or `30s` style duration). |
| `TIDECHECK_SCHEDULER_RECONCILE_INTERVAL` | `5m` | How often Quartz triggers are re-aligned with the `schedules` table. |
| `TIDECHECK_SCHEDULER_CHECKIN_INTERVAL` | `15000` | Quartz cluster check-in interval in milliseconds. |
| `TIDECHECK_SCHEDULER_INSTANCE_ID` | `AUTO` | Quartz node identity; `AUTO` derives a unique id per node. |
| `TIDECHECK_SCAN_STALE_TIMEOUT` | `PT2H` | A `RUNNING` scan job older than this is recovered as `FAILED` (ISO-8601 duration; non-positive disables the sweep). |
| `TIDECHECK_SCAN_MAX_CONCURRENT_JOBS` | `5` | Default number of scan jobs that run in parallel. The `scan.maxConcurrentJobs` app setting overrides it at runtime without a restart. |
| `TIDECHECK_SCAN_PERSIST_MAX_ATTEMPTS` | `3` | Attempts to persist findings before giving up when SQLite reports the database busy. |
| `TIDECHECK_SCAN_PERSIST_RETRY_INITIAL_BACKOFF` | `PT0.2S` | First retry delay for a busy findings write (ISO-8601 duration); the delay doubles per attempt. |
| `TIDECHECK_SCAN_PERSIST_RETRY_MAX_BACKOFF` | `PT2S` | Upper bound for the retry delay of a busy findings write (ISO-8601 duration). |
| `TIDECHECK_CODE_ANALYSIS_TIMEOUT` | `PT10M` | Maximum runtime for each Git or Semgrep process used by repository code analysis (ISO-8601 duration). |
| `TIDECHECK_CODE_ANALYSIS_REMOTE_TIMEOUT` | `PT30S` | Maximum runtime of the pre-save connectivity probe that lists the remote's branches (ISO-8601 duration). |
| `TIDECHECK_CODE_ANALYSIS_MAX_FILE_BYTES` | `524288000` (500 MiB) | Maximum size of an individual file Semgrep analyzes; larger files are skipped. |
| `SEMGREP_VERSION` | `1.144.0` | Semgrep CLI version installed when building the unified Docker image. |

## Operator accounts, roles, and password management

Operator accounts live in the `users` table and hold one of two roles (`users.role`):

| Role | Access |
|---|---|
| `ADMIN` | Full access to all operational areas, account management at `/users` (`/api/users`), and write access to application settings at `/settings` (`PUT /api/settings/general`, `PUT /api/settings/ai`, `POST /api/settings/ai/test`, `PUT /api/settings/scan`). |
| `MEMBER` | Access to Dashboard, Images, Vulnerabilities, Container Registries, Code Repositories, Scheduled Scans, AI Chat and finding explanations (when configured), `/account`, and read-only `/settings` (`GET /api/settings`, `GET /api/settings/scan`). Requests to `/api/users` or settings write endpoints return `403 {"error":"forbidden"}`. |

- **Role seeding and defaults**: The bootstrap operator (`TIDECHECK_ADMIN_USERNAME` / `TIDECHECK_ADMIN_PASSWORD`) is seeded as `ADMIN`, and operators that existed prior to the role migration are backfilled as `ADMIN`. New local accounts created via `/users` default to `MEMBER` unless created as `ADMIN`; accounts provisioned just-in-time via OIDC start as `MEMBER`.
- **Live enforcement**: `SessionFilter` resolves `role`, `status`, and `session_epoch` from the database on every authenticated request, so demotions, promotions, and account disables take effect immediately without waiting for JWT expiry.
- **Administrator guards**: The API refuses to demote, disable, or delete the last `ACTIVE` `ADMIN` account (`409 {"error":"last administrator"}`) and blocks administrators from changing their own role/status, deleting themselves, or resetting their own password through `/api/users/{id}/password`.
- **Self-service password management**: Any signed-in operator with a local password can change their password at `/account` (`POST /api/auth/password`). Passwords must be 12 to 128 characters, non-blank, different from the username (case-insensitive), and different from the current password. Changing a password rotates the PBKDF2 hash, increments `session_epoch` (revoking every other active session immediately), and issues a fresh `tidecheck_session` cookie to the current browser. Admin resets (`POST /api/users/{id}/password`) enforce the same policy and also invalidate all existing sessions of the target account. SSO-only accounts (`hasPassword: false`) cannot use password login or `/api/auth/password` (`409`).

## OpenID Connect (SSO)

Tidecheck supports optional single-provider OpenID Connect authentication using the authorization code flow with `state`, `nonce`, and PKCE via `quarkus-oidc`. It is disabled by default (`TIDECHECK_OIDC_ENABLED=false`), in which case no discovery request is made at startup, `GET /api/auth/config` reports `{"ssoEnabled": false, ...}`, `GET /api/auth/oidc/login` returns `401` without redirecting, and only local username/password sign-in is shown.

When `TIDECHECK_OIDC_ENABLED=true`, startup fails fast if `TIDECHECK_OIDC_ISSUER_URL`, `TIDECHECK_OIDC_CLIENT_ID`, or `TIDECHECK_OIDC_CLIENT_SECRET` is blank.

Register this redirect/callback URI at your identity provider:

```text
<base>/api/auth/oidc/callback
```

For example, `https://tidecheck.example.com/api/auth/oidc/callback` (or `http://localhost:8080/api/auth/oidc/callback` locally).

| Variable | Default | Purpose |
|---|---|---|
| `TIDECHECK_OIDC_ENABLED` | `false` | Set to `true` to enable OIDC sign-in on `/login` and activate the `quarkus-oidc` tenant. |
| `TIDECHECK_OIDC_ISSUER_URL` | — | OIDC issuer URL (required when `TIDECHECK_OIDC_ENABLED=true`). Used for discovery and strict `iss` claim verification. |
| `TIDECHECK_OIDC_CLIENT_ID` | — | Client ID registered with the identity provider (required when `TIDECHECK_OIDC_ENABLED=true`). |
| `TIDECHECK_OIDC_CLIENT_SECRET` | — | Client secret registered with the identity provider (required when `TIDECHECK_OIDC_ENABLED=true`). |
| `TIDECHECK_OIDC_PROVIDER_NAME` | `Single sign-on` | Display name rendered on the login screen button (`Continue with <provider>`). |
| `TIDECHECK_OIDC_JIT_PROVISION` | `true` | Automatically creates an `ACTIVE` `MEMBER` account (without a local password) on first sign-in for an unknown identity. When `false`, unknown identities redirect to `/login?error=not_provisioned`. |
| `TIDECHECK_OIDC_LINK_BY_EMAIL` | `false` | When `true`, links an unlinked external identity to a unique local account with a matching email only if the provider reports `email_verified=true` and the account has no existing link for the issuer. Never links by username. |

Identity resolution runs in order: existing `(issuer, subject)` link in `user_identities`, optional verified-email link (`TIDECHECK_OIDC_LINK_BY_EMAIL=true`), optional JIT provisioning (`TIDECHECK_OIDC_JIT_PROVISION=true`), or denial. Successful SSO login issues Tidecheck's normal `tidecheck_session` cookie with `authSource: "OIDC"`; provider access/refresh tokens are never stored server-side or exposed to the browser, and `POST /api/auth/logout` clears only the local Tidecheck session (RP-initiated IdP logout is not used).

## Application settings (database-managed)

Operational and AI provider settings are stored in the `app_settings` database table and managed through the `/settings` UI (`/api/settings`), **not** via environment variables. Defaults are supplied in code when no row exists. Any authenticated operator can read `GET /api/settings` (with secrets masked), while `PUT /api/settings/general`, `PUT /api/settings/ai`, and `POST /api/settings/ai/test` require the `ADMIN` role and stamp `updated_by` and `updated_at`.

| Key | Default | Description |
|---|---|---|
| `scan.defaultScanners` | `trivy,grype` | Comma-separated scanners preselected for manual scans and new schedules. Must be a non-empty subset of `trivy`, `grype`, `syft`, and `dockle`. |
| `ai.provider.mode` | `none` | AI provider mode: `none` (AI Chat hidden from navigation, `/ai-chat` redirects to dashboard, proxy and finding explanation endpoints return `409`), `builtin` (uses the shipped deterministic local assistant without requiring an endpoint or key), or `openai-compatible` (uses an OpenAI-compatible Chat Completions endpoint such as OpenAI, Azure-compatible gateways, Ollama `/v1`, LM Studio, or vLLM). |
| `ai.provider.endpoint` | `""` | Base URL for `openai-compatible` mode (e.g. `https://api.openai.com/v1` or `http://host.docker.internal:11434/v1`). Must use `http://` or `https://` when `mode` is `openai-compatible`. |
| `ai.provider.modelId` | `""` | Server-pinned model identifier used for `openai-compatible` chat completions and finding explanations. Required (non-blank) when `mode` is `openai-compatible`; cannot be overridden from the browser. |
| `ai.provider.apiKey` | `""` | Optional bearer token / API key for the upstream provider. **Write-only**: stored server-side and never returned by `GET /api/settings` or any other API response, log line, or frontend bundle (`GET /api/settings` returns only `ai.apiKeyConfigured`). Omitting `apiKey` on update preserves the stored key; sending `clearApiKey: true` deletes it. |
| `ai.provider.reasoningEffort` | `medium` | Reasoning effort forwarded by the chat transport (`low` \| `medium` \| `high`). |
| `ai.provider.requireConfirmation` | `false` | Whether AI chat tool calls require explicit operator confirmation (`true` \| `false`). |

`capabilities.aiChat` and `capabilities.findingExplanation` are both derived from `ai.provider.mode != none`. Chat completions proxy through `POST /api/ai/chat/completions` (where the backend injects the stored API key and forces the pinned `modelId`), per-finding explanations stream server-authored advisory text from `POST /api/findings/{id}/explain` without modifying finding triage state, and administrators can probe upstream reachability with `POST /api/settings/ai/test`.

## Scheduling

Scheduled scans run on Quartz. The `schedules` table is the source of truth; Quartz only holds the triggers.

- **PostgreSQL** (default): Quartz uses its JDBC job store (`jdbc-cmt`) with the cluster manager enabled, so every node shares the `QRTZ_*` tables and each trigger fires on exactly one node. Start several nodes against the same database behind your proxy; Flyway creates the `QRTZ_*` tables.
- **SQLite**: a local file cannot be shared, so Quartz runs with an in-memory store and without clustering. All triggers are rebuilt from the `schedules` table at startup, so a restart reschedules everything correctly. Only run one node per SQLite file.

Every change made through the API is applied to Quartz after the database transaction commits, and a periodic reconciler (`TIDECHECK_SCHEDULER_RECONCILE_INTERVAL`) removes triggers whose schedule was deleted out of band (for example by an image cascade delete) and fails scans abandoned by a node that stopped checking in. `scan_jobs.worker_id` records which node claimed a running scan: a node only fails scans it owned itself on restart, or scans owned by nodes that stopped checking in, never a live peer's scan.

## Registry providers

Container registries are typed as one of `DOCKER_HUB`, `GHCR`, `GITLAB`, `GITEA`, `GENERIC`, `NEXUS3`, `AZURE` or `GAR`. `GET /api/registries/types` returns the supported list and the UI renders it from that endpoint with translated labels.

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

## Code repository analysis

Code analysis belongs to code repositories, which are separate from container registries: a code repository holds a Git URL and branch and is served at `/api/code-repositories`. In **Code Repositories → code repository details**, set the source URL and branch, then save and use **Analyze code**. The branch defaults to `main`. Git source URLs must use HTTP(S) or SSH and are validated locally; the API does not contact the remote until a job runs.

An optional Git credential supports private HTTP(S) sources. Credentials are encrypted at rest with the application credential key, are write-only (never returned by API responses), and are not placed in the clone command line. SSH URLs do not use the HTTP credential field; configure any required SSH access in the runtime environment. Editing or removing the code repository is available from its detail page.

Before saving, the form offers **Check connection**. It calls `POST /api/code-repositories/connectivity` with the entered Git URL (plus the typed credential, or the stored one when the URL matches an existing code repository) and runs `git ls-remote --symref --heads`. A reachable remote returns `reachable: true` along with its default branch and advertised branches, which the form uses to prefill the repository name and to offer the branch as a selector, so a repository is never saved against a branch that does not exist. An unreachable remote returns `reachable: false` with git's own diagnostic in `message` instead of failing the request. The probe never prompts for credentials (`GIT_TERMINAL_PROMPT=0`) and is limited to 30 seconds by default (`TIDECHECK_CODE_ANALYSIS_REMOTE_TIMEOUT`).

Jobs run asynchronously with the bundled Git CLI and Semgrep CLI (`1.144.0` by default). They record the selected branch, checked-out commit, status, timestamps, finding counts, and normalized findings. Findings include the Semgrep rule, severity, repository-relative path, line range, message, and code snippet; displayed text fields are capped at 500 characters. They are stored separately from image scan findings.

Each run also inventories the checked-out source: known text files (dependency and build directories such as `node_modules`, `target`, or `.git` are skipped, and the listing stops at 5000 files) with their language and line count. The inventory is exposed by `GET /api/code-repositories/{id}/code-analysis/summary` together with the newest run (any status) and the newest completed run, and the repository detail page renders the summary, the language breakdown, the file listing with per-file finding counts, and the analyses inline. `GET /api/code-repositories` includes `latestAnalysis` (job id, status, finish time, total findings, and counts per severity) for each repository's newest completed analysis, which the list page shows as vulnerability badges; repositories without a completed analysis show a dash. The container registry list no longer shows a credential column.

Each Git or Semgrep process is limited to 10 minutes by default (`TIDECHECK_CODE_ANALYSIS_TIMEOUT`). Semgrep skips individual files larger than 500 MiB by default (`TIDECHECK_CODE_ANALYSIS_MAX_FILE_BYTES`). Adjust these values in the Compose environment for workload needs; Semgrep and Git must be present on `PATH` when running outside the bundled image. `SEMGREP_VERSION` changes the Semgrep version at image build time, not runtime.

Failed jobs retain a concise `errorMessage` diagnostic prefixed with the stage (`git:`, `inventory:`, `semgrep:`, or `interrupted:`). For example, a missing branch or an inaccessible remote fails during checkout; malformed Semgrep JSON or a non-zero run with no findings fails during analysis. Review the job history on the code repository detail page for status and diagnostics. Job and finding history is deleted with its code repository.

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

The schema was consolidated into a single baseline per dialect (`V1__schema.sql`) on 2026-12-10. Since then, never remove or edit a migration file that a database has already applied; add a new corrective migration instead. A database created before the consolidation must be recreated (or restored from a backup) because its stored history no longer matches the baseline checksum.

## Verification without Docker

```bash
sh -n scanners/download.sh
DEST=$(mktemp -d) && sh scanners/download.sh amd64 "$DEST"
docker compose -f docker-compose.example.yml config --quiet
```

`docker compose config` parses the file without contacting the daemon; building images and running Dev Services require a working Docker daemon (CI provides one).
## Subpath deployment

The container can be mounted under any path (for example `https://homelab.internal/tidecheck/`) without rebuilding the image:

- Set `TIDECHECK_BASE_PATH=/tidecheck` on the container. The entrypoint normalizes it (leading and trailing slash) and nginx injects it as `<base href>` into `index.html`; the SPA derives every route, asset and API URL from it.
- Point the reverse proxy at the container root, stripping the prefix:

  ```nginx
  location = /tidecheck { return 301 /tidecheck/; }
  location /tidecheck/ {
      proxy_pass http://tidecheck:8080/;
      proxy_set_header Host $host;
      proxy_buffering off;
      proxy_read_timeout 3600s;
  }
  ```

- The trailing slash matters: `/tidecheck` must redirect to `/tidecheck/`, otherwise the browser resolves the base one level up.
- `TIDECHECK_AUTH_ALLOWED_ORIGINS` keeps being the origin (scheme + host, no path), for example `https://homelab.internal`.
- OIDC is the one flow the container cannot prefix by itself: the backend emits `/api/auth/oidc/*` paths. Either route those paths to the app as well, or use a subdomain for SSO deployments.