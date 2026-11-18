# Proposal: Tidecheck MVP — Container CVE Analysis

## Intent

- Dashboard to ingest images, scan CVEs, triage findings.
- **Detected**: greenfield — `RFP.txt`, `openspec/`, `.agents/`, `.atl/`; no code/CI/tests; not git.
- **Planned**: all below derives from `RFP.txt`.

## Scope

### In Scope
- Sidebar: Dashboard, Images, Vulnerabilities, Repositories, Scheduled Scans.
- Trivy, Grype, Syft, Dockle; pinned + checksums.
- Quarkus/GraalVM; Vue 3 + shadcn-vue + Tailwind; PostgreSQL.
- Multi-arch Docker amd64/arm64; `docker-compose.example.yml`.
- Actions: CI; `v*.*.*` → draft + artifacts; release → ghcr.
- Local auth.

### Out of Scope
- Active SQLite, docker socket, runtime downloads, OIDC/SSO.
- Distributed agents/S3, OSV/Dive, copied HarborGuard source (AGPL-3.0).

## Capabilities

> Each becomes `openspec/specs/<name>/spec.md`.

### New Capabilities
- `dashboard-overview`: KPIs and activity.
- `image-management`: registry pull, archive import, inventory.
- `scanner-orchestration`: SPI, 4 adapters, async jobs, reports.
- `vulnerability-triage`: findings, severity, status.
- `repository-connections`: sources, credentials.
- `scheduled-scans`: cron triggers, run history.
- `local-auth`: hashed credentials, secure session.
- `multiarch-packaging`: amd64/arm64 images, compose.
- `release-pipeline`: CI, draft release, ghcr publish.

### Modified Capabilities
- None (no existing specs).

## Approach

- Single Quarkus container; async boundary (scheduler + DB jobs).
- PostgreSQL via datasource abstraction; SQLite deferred; migrations.
- One `findings` table + raw artifact; no per-scanner tables.
- RFP release order + HarborGuard multi-arch rigor; CI builds only.

### Locked assumptions
- `shadcn` → `shadcn-vue` (Vue), not React.
- Pull by reference + archive import; no docker socket (offline).
- Local auth in scope (RFP silent; scans privileged).
- One findings model + raw artifact (no triple-persistence drift).
- RFP release order, not HarborGuard inverse (requested flow).

## Affected Areas

| Area | Impact | Description |
|---|---|---|
| backend/ | New | API, scanners, scheduler, auth, migrations |
| frontend/ | New | Vue views, router, API client |
| workflows/docker | New | CI/release, images, compose |

## Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| Native image | Med | Per-arch native CI |
| Scanner binaries | Med | Pin + checksum |
| AGPL-3.0 | Low | Functional reference |
| No auth | High | Local auth, localhost |

## Rollback Plan

- Pre-release: delete new trees/workflows; no external state.
- Post-release: revert tag/workflows, `latest` → last-good, delete bad tag, restore DB.

## Dependencies

- amd64/arm64 runners, ghcr creds, pinned binaries, GraalVM + Node; test runners before TDD.

## Success Criteria

- [ ] 5 views; image/repo/schedule CRUD.
- [ ] 4 scanners; findings + raw report stored.
- [ ] Cron scan + history recorded.
- [ ] `v*.*.*` → draft + artifacts; publish → ghcr multi-arch.
- [ ] Compose stack starts; anonymous access denied.
