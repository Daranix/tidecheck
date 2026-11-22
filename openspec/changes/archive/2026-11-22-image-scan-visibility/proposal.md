# Proposal: Per-image scan visibility in Vulnerabilities

## Intent

- Scans are currently only visible in the Dashboard "Recent scans" card and in the per-schedule Runs sheet. Operators cannot answer, from the Vulnerabilities area, "what was the last scan for this image and did it fail?".
- **Detected**: `DashboardService.summary()` exposes `recentJobs` (5); `ScanJobService.history(Long)` already returns up to 100 jobs but has no HTTP endpoint; `ScanJob.errorMessage` already stores scanner warnings/failures; `VulnerabilitiesView.vue` only renders findings.
- **Requested**: replicate the image listing inside Vulnerabilities, show the latest scan status per image, drill into the full scan list for that image, and show why a scan failed.

## Scope

### In Scope
- Vulnerabilities view gains a tabbed layout: `Findings` (current behavior, unchanged) and `Images` (per-image scan overview).
- Per-image overview: reference, architecture, source, last scan status, last scan timestamps, duration, total scan count, and inline failure reason.
- Per-image history: every scan job for that image, newest first, with status, scanners, trigger, timestamps, duration, and the full diagnostic message.
- Read-only scan endpoints: `GET /api/scans/overview` and `GET /api/scans?imageId=&limit=`.
- Failure diagnostics hardening: sanitize/truncate scanner stderr before it is persisted in `error_message`.
- Startup recovery: `RUNNING` jobs left behind by a restart are marked `FAILED` with an explicit reason.
- i18n keys in `en`, `es`, and `MessageSchema`.

### Out of Scope
- New persistence columns for separate fatal errors vs warnings (single `error_message` diagnostic string is kept).
- Changing the findings data model, finding triage flow, or severity aggregation.
- Notifications, webhooks, metrics, or alerting on failed scans.
- Live push (SSE/WebSocket); the view polls while a job is active.
- Multi-instance job ownership or distributed locks.
- Per-image scan comparison/diff between runs.

## Capabilities

### New Capabilities
- `scan-job-visibility`: per-image latest-scan overview, per-image scan history, failure diagnostics contract, interrupted-job recovery, and the Vulnerabilities image tab.

### Modified Capabilities
- None. `vulnerability-triage` (findings list/triage) and `scanner-orchestration` (job lifecycle) keep their existing requirements; the new capability adds read models and UI on top of them without changing their contracts.

## Approach

- Add a dedicated read model instead of widening `ImageView`: `ScanOverviewService` composes active images with the latest job per image and a per-image scan count, and returns `ImageScanOverview` records. `ImageView` consumers (Images view, mappers, tests) stay untouched.
- One new resource owns `/api/scans`: `GET /api/scans/overview`, `GET /api/scans`, and the existing `POST /api/scans` moved out of `ScheduleResource`.
- Reuse `JobView` for every job projection (overview `lastJob`, history, dashboard, schedule runs) so the frontend has one job shape.
- Keep `error_message` as the single diagnostic string with a documented format (`<scanner>: <reason>` causes joined by ` | `). The UI splits it for display; no Flyway migration is required.
- Recover stale `RUNNING` jobs on application start; this is safe because the MVP runs a single container instance.
- Frontend: tabbed `VulnerabilitiesView`, a new `scans` Pinia store, an image scan table, and a history sheet. Poll only while the latest job is `QUEUED`/`RUNNING`.

## Locked assumptions

- `scan_jobs.image_id` is the only grouping key; a job belongs to exactly one image.
- Identities are monotonic, so `max(id) per image_id` identifies the newest job (same ordering used by `ScanJobService.recent`).
- One application instance processes jobs (`ScanScheduler` + in-process `ScanExecutor`); startup recovery never races a live worker.
- The diagnostic string is user-facing English API data, not an i18n key (existing convention for backend messages).
- Truncating the persisted diagnostic does not lose data: the raw scanner report remains in `scan_jobs.raw_report`.

## Affected Areas

| Area | Impact | Description |
|---|---|---|
| `backend/src/main/java/io/tidecheck/scan/` | Modified | Read queries, overview service, diagnostics sanitizing, stale-job recovery |
| `backend/src/main/java/io/tidecheck/api/` | Modified | New `ScanResource`; `POST /api/scans` moved out of `ScheduleResource` |
| `backend/src/test/java/io/tidecheck/` | Modified | Overview/history endpoints, diagnostics, recovery |
| `frontend/src/api/types.ts`, `frontend/src/stores/scans.ts` | Modified/New | Scan overview + history types and store |
| `frontend/src/views/VulnerabilitiesView.vue` | Modified | Tabs, URL sync, polling, scan-now integration |
| `frontend/src/components/scans/`, `frontend/src/components/shared/` | New | Image scan table, history sheet, diagnostics renderer |
| `frontend/src/i18n/{schema.ts,locales/en.ts,locales/es.ts}` | Modified | `scans.*` message keys |
| `frontend/tests/` | Modified | Unit + e2e coverage for the new tab |

## Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| Overview query degrades with many jobs | Low | `max(id) group by image_id` + existing `scan_jobs_image_id_idx`; counts use `group by`; no per-image loop |
| Diagnostic string too large / noisy (stderr, ANSI) | Med | Strip ANSI, collapse whitespace, cap each cause at 500 chars in `ScanExecutor` |
| Long stderr already persisted before this change | Med | UI renders defensively (truncate with tooltip, split on ` \| `) |
| Stale recovery wrong in a multi-instance deploy | Low | Locked to single-instance MVP; documented in design; revisit with a lease/owner column |
| Two owners of `/api/scans` during refactor | Med | Move `POST /api/scans` in the same task that creates `ScanResource`; endpoint contract unchanged |
| Polling floods the API | Low | Only while a latest job is QUEUED/RUNNING, fixed 10s interval, stopped on unmount |
| `syncRouteQuery` drops the `tab` query param | Med | Explicit task to preserve `tab` in `VulnerabilitiesView.syncRouteQuery` |

## Rollback Plan

- Frontend: revert the Vulnerabilities tab work; Findings tab keeps working because its component tree and store are unchanged.
- Backend: remove `ScanResource` GETs and restore `POST /api/scans` in `ScheduleResource`; no schema change was applied, so no DB rollback is needed.
- Recovery: the only data write is `RUNNING → FAILED` at startup; re-running a scan is safe and idempotent (findings are keyed by `scan_job_id`).

## Dependencies

- Existing PostgreSQL schema (`scan_jobs`, `scan_jobs_image_id_idx`) — no migration.
- `ui/tabs` shadcn-vue primitives already vendored in `frontend/src/components/ui/tabs/`.
- `@vueuse/core` (`useIntervalFn`) already a dependency.
- `EntityMapper.toJobView(ScanJob, String)` already exists.

## Success Criteria

- [x] Vulnerabilities shows two tabs; Findings behavior and deep links (`severity`, `status`, `imageId`, `q`) are unchanged.
- [x] Images tab lists every active image with its latest scan status, timestamps, duration, and total scan count.
- [x] A `FAILED` last scan shows a readable reason inline and the full reason in the history sheet.
- [x] History sheet lists every job for the selected image, newest first.
- [x] `GET /api/scans/overview` and `GET /api/scans?imageId=` are authenticated, tested, and documented in design.md.
- [x] Jobs interrupted by a restart no longer remain `RUNNING` forever.
- [x] `mvn -B verify`, `npm run typecheck`, `npm run test:unit`, and `npm run test:e2e` pass.
