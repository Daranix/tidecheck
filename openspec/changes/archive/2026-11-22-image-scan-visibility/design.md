# Design: Per-image scan visibility in Vulnerabilities

## Technical Approach

Backend-first read model, then a tabbed UI on top of it.

- `ScanOverviewService` (new, `io.tidecheck.scan`) composes:
  - active images from `ImageService.list()`;
  - the newest `ScanJob` per image via a single HQL query;
  - per-image job counts via a single grouped JPQL query.
  It returns one flat `ImageScanOverview` record per image, with the nested `lastJob` reused from `ScanJobService.JobView`.
- `ScanResource` (new, `io.tidecheck.api`, `@Path("/api/scans")`) owns the scan read surface and the existing enqueue command:
  - `GET /api/scans/overview`
  - `GET /api/scans?imageId=&limit=`
  - `POST /api/scans` (moved from `ScheduleResource`, same request/response contract)
- `VulnerabilitiesView.vue` becomes tabbed. The Findings tab keeps its current markup, filters, and store; the Images tab mounts the new scan table. The active tab is reflected as `?tab=images` so refresh and deep links work.
- `stores/scans.ts` owns the overview and the per-image history. History is loaded lazily when a row opens the sheet.
- Polling is scoped: `useIntervalFn(load, 10_000)` runs only while at least one overview row has a `QUEUED`/`RUNNING` latest job.

## Architecture Decisions

| Option | Tradeoff | Decision | Rationale |
|---|---|---|---|
| Dedicated `/api/scans/overview` read model (vs widening `ImageView`/`/api/images`) | One extra endpoint + DTO | ✅ | `ImageView` is consumed by Images view, MapStruct and tests; scan state is a different read concern. Keeps the change additive and reversible. |
| Separate history endpoint (vs embedding all jobs in the overview) | Second request when opening the sheet | ✅ | Overview stays O(images); history is capped and only fetched for the selected image. |
| Reuse `JobView` (vs new scan DTO) | DTO tied to job projection | ✅ | Dashboard, schedule runs, and the new views render the same job shape; one mapper, one frontend type. |
| Keep a single `error_message` diagnostic string (vs new `errors`/`warnings` columns) | Cannot filter fatal vs warning in SQL | ✅ | No migration; existing rows remain readable; the UI labels the text by status. Splitting columns is deferred until a real query need appears. |
| Document `error_message` as `cause \| cause` with `<scanner>: <reason>` (vs JSON) | Parsing convention instead of typed payload | ✅ | Human-readable in `psql`/logs; the UI split is trivial; keeps `finish()` signature and tests intact. |
| Move `POST /api/scans` into `ScanResource` (vs two classes on the same path) | Touches `ScheduleResource` | ✅ | One owner per resource path; the public contract (`202` + `JobView`) does not change. |
| Tabs inside Vulnerabilities with `?tab=images` (vs a new route/sidebar entry) | View file grows | ✅ | Explicit product request: the image listing lives inside Vulnerabilities; a new sidebar area would duplicate the navigation model. |
| Polling every 10s while active (vs SSE/WebSocket) | Slight staleness | ✅ | Scheduler tick is 30s; no new transport, proxy, or auth concerns; manual refresh always available. |
| Startup recovery of `RUNNING` jobs (vs heartbeat/leases) | Unsafe with >1 instance | ✅ | Locked single-instance MVP; prevents permanent `RUNNING` rows after a restart. |

## Data Flow

```
Vulnerabilities / Images tab
        |
        | GET /api/scans/overview
        v
ScanResource --> ScanOverviewService --> ImageService.list()          (active images)
                                   \--> ScanJob max(id) group by image (latest job)
                                   \--> ScanJob count group by image   (scanCount)
                                   \--> EntityMapper.toJobView         (nested lastJob)
        |
        | GET /api/scans?imageId=5&limit=100
        v
ScanJobService.history(imageId, limit) --> EntityMapper.toJobView  --> ImageScanHistorySheet

ScanExecutor --failure--> ScanJobService.finish(..., diagnostics)
                                   |
                                   v
                        scan_jobs.error_message  --> inline reason + history sheet

Application start --> ScanJobService.recoverStale() --> RUNNING jobs become FAILED
```

## File Changes

| File | Action | Purpose |
|---|---|---|
| `backend/src/main/java/io/tidecheck/scan/ScanJobService.java` | Modify | Add `latestByImage()`, `countsByImage()`, `history(imageId, limit)`, `recoverStale()`; keep `finish()` contract |
| `backend/src/main/java/io/tidecheck/scan/ScanOverviewService.java` | Create | Compose `ImageScanOverview` (image + `scanCount` + `lastJob`) |
| `backend/src/main/java/io/tidecheck/api/ScanResource.java` | Create | `GET /api/scans/overview`, `GET /api/scans`, `POST /api/scans` |
| `backend/src/main/java/io/tidecheck/api/ScheduleResource.java` | Modify | Remove `ScanRequest` + `POST /scans` (kept: schedules CRUD and `/schedules/{id}/runs`) |
| `backend/src/main/java/io/tidecheck/scan/ScanExecutor.java` | Modify | Sanitize/cap scanner failure messages before persisting diagnostics |
| `backend/src/main/java/io/tidecheck/scan/ScanScheduler.java` | Modify | Recover stale jobs on `StartupEvent` before the first tick |
| `backend/src/main/java/io/tidecheck/scan/ScanDiagnostics.java` | Create | Static sanitizer: strip ANSI, collapse whitespace, cap to 500 chars |
| `frontend/src/api/types.ts` | Modify | `ImageScanOverviewView`, keep `JobView` |
| `frontend/src/stores/scans.ts` | Create | Overview + history async resources, `load`, `loadHistory`, auto-refresh helpers |
| `frontend/src/views/VulnerabilitiesView.vue` | Modify | Tabs, `?tab=` sync, lazy overview load, polling, scan-now wiring |
| `frontend/src/components/scans/ImageScanTable.vue` | Create | Image listing replica with last-scan columns and failure reason |
| `frontend/src/components/scans/ImageScanHistorySheet.vue` | Create | All jobs for one image, newest first, full diagnostics |
| `frontend/src/components/shared/ScanDiagnostics.vue` | Create | Renders `cause \| cause` as lines; `truncate` prop for table cells |
| `frontend/src/components/images/TriggerScanSheet.vue` | Modify | Narrow `image` prop to `Pick<ImageView, 'id' \| 'reference' \| 'architecture'>` so overview rows can reuse it |
| `frontend/src/i18n/schema.ts`, `locales/en.ts`, `locales/es.ts` | Modify | New `scans.*` keys |
| `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java` | Modify | Overview/history/recovery endpoint coverage |
| `backend/src/test/java/io/tidecheck/scan/ScanExecutorTest.java` | Modify | Diagnostic sanitizing/truncation assertions |
| `frontend/tests/unit/{stores,views,components-shared}.spec.ts` | Modify | Store, tab, table, sheet, diagnostics coverage |
| `frontend/tests/e2e/workflows.spec.ts` | Modify | Tab switch + failure reason rendering with mocked `/api/scans/**` |

## Interfaces / Contracts

All endpoints require the existing session cookie and live under `/api`.

### `GET /api/scans/overview`

`200` — one entry per `ACTIVE` image, ordered by `reference` ascending:

```json
[
  {
    "imageId": 5,
    "reference": "ghcr.io/acme/api:1.4.0",
    "architecture": "amd64",
    "sourceType": "REGISTRY",
    "scanCount": 3,
    "lastJob": {
      "id": 42,
      "imageId": 5,
      "imageReference": "ghcr.io/acme/api:1.4.0",
      "scheduleId": null,
      "status": "FAILED",
      "scanners": ["trivy", "grype"],
      "triggeredBy": "scheduler",
      "errorMessage": "trivy failed with exit code 1: [stderr…] | grype timed out after 300s",
      "createdAt": "2026-11-19T09:00:00Z",
      "startedAt": "2026-11-19T09:00:02Z",
      "finishedAt": "2026-11-19T09:02:11Z"
    }
  },
  {
    "imageId": 6,
    "reference": "docker.io/library/nginx:1.27",
    "architecture": "arm64",
    "sourceType": "REGISTRY",
    "scanCount": 0,
    "lastJob": null
  }
]
```

### `GET /api/scans?imageId={id}&limit={n}`

- `imageId` optional; when absent, returns jobs across all images (capped).
- `limit` optional, default `100`, clamped to `1..200`.
- `200` with `JobView[]`, newest first (`id desc`).
- `404` `{ "error": "image not found" }` when `imageId` is provided but the image does not exist.
- `200 []` when the image exists but has no jobs.

### `POST /api/scans`

Unchanged: `202` + `JobView`; validation unchanged (`imageId` positive, at least one supported scanner).

### Diagnostic string contract (`scan_jobs.error_message`)

- One cause per failing scanner: `<scanner>: <reason>`.
- Job-level causes: `image not found`, `unable to persist results: <reason>`,
  `interrupted: application restarted before the scan finished`.
- Causes joined with ` | ` in scanner evaluation order.
- Each cause is sanitized (ANSI stripped, whitespace collapsed) and capped at 500 characters with `…`.
- `FAILED`: all causes are fatal (no scanner succeeded, or persistence failed).
- `COMPLETED`: the text only contains non-fatal warnings (partial scanner failure, stderr output).
- `raw_report` keeps the untruncated per-scanner artifacts, so no information is lost.

## Frontend Composition

`VulnerabilitiesView.vue`

- `Tabs` with `findings` (default) and `images`.
- `activeTab` initialized from `route.query.tab` (only `images` is accepted) and written back on change.
- `syncRouteQuery()` (used by findings filters) must preserve `tab`; `applyRouteFilters()` must ignore it.
- Overview is loaded lazily on first activation of the Images tab, and immediately on mount when the URL already has `?tab=images`.
- `useIntervalFn` polls `scans.load()` every 10s only while `scans.hasActiveJob` is true.
- Keep the existing findings `<search>` block inside the Findings tab only.

`ImageScanTable.vue`

- Columns: Reference, Architecture, Source, Last scan, Started, Duration, Scans, Actions.
- Last scan cell: `JobStatusBadge`; when `status === 'FAILED'`, an inline `ScanDiagnostics` line (truncated, `title` with full text).
- `lastJob === null` renders `t('scans.neverScanned')` instead of a badge.
- Actions: "History" opens the sheet; "Scan now" opens the existing `TriggerScanSheet` with the row image.

`ImageScanHistorySheet.vue`

- Props: `image` (`{ id, reference } | null`), `open`.
- On open calls `scans.loadHistory(image.id)`; shows skeleton, error alert, empty state, or the table.
- Row: `#id`, status, scanners, started, duration, trigger, diagnostics. Full diagnostics are rendered as one line per cause inside a destructive alert for `FAILED`, and as muted text for `COMPLETED` warnings.

`ScanDiagnostics.vue`

- Props: `message: string | null`, `truncate?: boolean`.
- Splits on ` | `, trims, drops empties, renders a `<ul>` (or a single truncated line when `truncate`).

## Test Strategy

- Backend unit (`ScanExecutorTest`): failing scanner message is sanitized (no ANSI, collapsed whitespace) and capped; all-fail still yields `FAILED`; partial failure stays `COMPLETED` with a diagnostic.
- Backend integration (`ApiIntegrationTest`, `@Tag("integration")`): 401 anonymous; overview returns `lastJob: null` and `scanCount: 0` for an unscanned image; overview picks the newest job and its count; history filters by `imageId`, respects `limit`, 404s for an unknown image; stale `RUNNING` recovery flips status and sets the reason.
- Frontend unit: `stores.spec.ts` (overview/history URLs and state), `views.spec.ts` (tab switch, `?tab=images`, FAILED reason, history request), `components-shared.spec.ts` (`ScanDiagnostics` split/truncate).
- E2E (`workflows.spec.ts`): mock `/api/scans/overview` with a failed job, open Vulnerabilities, switch to Images, assert badge + reason, open history sheet.
- Manual: queue a scan with an unavailable scanner binary and confirm the inline reason matches the history sheet.

## Compatibility / Migration

- No Flyway migration: the schema already supports this read model.
- No breaking API change: `POST /api/scans` keeps its path, payload, and status code.
- Existing `error_message` rows render through the same splitter; oversized legacy text is truncated in the UI only.
- `ImageView` and `/api/images` are untouched, so Images view and its tests need no changes.

## Non-Goals

- Detecting which scanner produced which finding in the overview (findings already carry `scanner`).
- Persisting structured diagnostics (JSON or separate columns).
- Cancelling or retrying jobs from the UI.
- Comparing two scans of the same image.
