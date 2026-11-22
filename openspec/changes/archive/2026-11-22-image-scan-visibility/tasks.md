# Tasks: Per-image scan visibility in Vulnerabilities

## Review Workload Forecast

| Field | Value |
|---|---|
| Estimated changed lines | 900–1,300 |
| 400-line budget risk | High |
| 800-line budget risk | Medium |
| Chained PRs recommended | Yes |
| Suggested split | PR1 backend; PR2 frontend overview tab; PR3 history sheet + e2e |
| Delivery strategy | auto-chain |
| Chain strategy | stacked-to-main |

Decision needed before apply: No
Chained PRs recommended: Yes
Chain strategy: stacked-to-main
400-line budget risk: High
800-line budget risk: Medium

Project budget 800 lines (openspec/config.yaml) overrides the skill default 400; both are recorded for the literal guard. Production code is split by layer so each PR is reviewable on its own; backend lands first because the frontend types depend on the response shape.

### Suggested Work Units

| Unit | Scope | Base | Verify |
|---|---|---|---|
| 1 | Backend read model + diagnostics + recovery | main | `mvn -B verify` + integration profile |
| 2 | Frontend store, i18n, image scan tab | PR 1 | typecheck + unit tests |
| 3 | History sheet + diagnostics component + e2e | PR 2 | unit + e2e |

## Phase 1: Backend diagnostics

- [x] 1.1 `backend/src/main/java/io/tidecheck/scan/ScanDiagnostics.java` (new): `sanitize(String)`, `describe(String scanner, Throwable cause)`, `join(List<String>)`; strip ANSI (`\u001B\[[;\d]*m`), collapse whitespace, cap each cause at 500 chars with `…`.
  - Acceptance: `describe("trivy", new IllegalStateException("boom"))` → `trivy: boom`; long input is capped; null/blank reason falls back to the exception simple name.
- [x] 1.2 `backend/src/main/java/io/tidecheck/scan/ScanExecutor.java`: use `ScanDiagnostics` for every scanned failure and for the `unable to persist results` cause; keep `artifacts.putObject(name).put("error", reason)`; do not change `jobService.finish(...)` signature.
  - Acceptance: persisted message is sanitized; `raw_report` still holds the untouched per-scanner artifacts.

## Phase 2: Backend read model

- [x] 2.1 `backend/src/main/java/io/tidecheck/scan/ScanJobService.java`:
  - `latestByImage()` → `List<ScanJob>` via `ScanJob.find("id in (select max(j.id) from ScanJob j group by j.imageId)")`.
  - `countsByImage()` → `Map<Long, Long>` via grouped JPQL `select j.imageId, count(j) from ScanJob j group by j.imageId`.
  - `history(Long imageId, int limit)` with clamped `1..200` (keep the existing no-arg overload delegating with `100`).
  - `recoverStale()` → `@Transactional`; every `RUNNING` job becomes `FAILED`, `finishedAt = now()`, `errorMessage = "interrupted: application restarted before the scan finished"`.
  - Acceptance: no N+1; no schema change; existing `history(Long)` callers keep compiling.
- [x] 2.2 `backend/src/main/java/io/tidecheck/scan/ScanOverviewService.java` (new): `@ApplicationScoped`; inject `ImageService`, `ScanJobService`, `EntityMapper`.
  - `record ImageScanOverview(Long imageId, String reference, String architecture, Image.SourceType sourceType, long scanCount, ScanJobService.JobView lastJob)`.
  - `list()` composes `ImageService.list()` (sort by reference in-memory or via query), latest jobs by image, and counts; missing job → `null`; missing count → `0`.
  - Acceptance: one entry per active image; no per-image queries.
- [x] 2.3 `backend/src/main/java/io/tidecheck/api/ScanResource.java` (new, `@Path("/api/scans")`):
  - `GET /overview` → `List<ImageScanOverview>`.
  - `GET /` with `@QueryParam("imageId") Long imageId`, `@QueryParam("limit") Integer limit`; 404 `{"error":"image not found"}` when the image is unknown; otherwise `JobView[]`.
  - `POST /` with the existing `ScanRequest` validation and `202` + `JobView` (moved from `ScheduleResource`).
  - Acceptance: authenticated-only by the existing `SessionFilter`; `POST` behavior identical to today.
- [x] 2.4 `backend/src/main/java/io/tidecheck/api/ScheduleResource.java`: delete `ScanRequest` and the `POST /scans` method; keep schedules CRUD and `/schedules/{id}/runs` untouched.
- [x] 2.5 `backend/src/main/java/io/tidecheck/scan/ScanScheduler.java`: add `void onStart(@Observes StartupEvent event)` calling `jobService.recoverStale()` before the first tick; inject `ScanJobService`.
  - Acceptance: no `RUNNING` job survives a restart; the tick method is unchanged.

## Phase 3: Frontend data layer

- [x] 3.1 `frontend/src/api/types.ts`: add
  ```ts
  export interface ImageScanOverviewView {
    imageId: number
    reference: string
    architecture: string
    sourceType: 'REGISTRY' | 'ARCHIVE'
    scanCount: number
    lastJob: JobView | null
  }
  ```
- [x] 3.2 `frontend/src/stores/scans.ts` (new): `useAsyncData` for `GET /scans/overview` and for `GET /scans?imageId=..&limit=100` (`[id: number]` args, `resetOnExecute: true` like `schedules.runs`).
  - Expose `overview`, `overviewLoading`, `overviewError`, `load`, `history`, `historyLoading`, `historyError`, `loadHistory(id)`, `hasActiveJob` (`QUEUED`/`RUNNING`), `clear`.
- [x] 3.3 `frontend/src/i18n/schema.ts` + `locales/en.ts` + `locales/es.ts`: add a `scans` section with `tabFindings`, `tabImages`, `imagesTitle`, `imagesDescription`, `reference`, `architecture`, `source`, `sourceRegistry`, `sourceArchive`, `lastScan`, `neverScanned`, `started`, `duration`, `scanCount`, `history`, `historyTitle`, `historyDescription`, `historyEmpty`, `failureReason`, `warnings`, `refresh`, `scanNow`.
  - Acceptance: `MessageKey` derives automatically; both locales stay structurally identical (`i18n.spec.ts` green).

## Phase 4: Frontend overview tab

- [x] 4.1 `frontend/src/components/shared/ScanDiagnostics.vue` (new): props `message: string | null`, `truncate?: boolean`; split on ` | `, trim, render as lines; `truncate` renders one clipped line with `title`.
- [x] 4.2 `frontend/src/components/images/TriggerScanSheet.vue`: narrow the prop to `Pick<ImageView, 'id' | 'reference' | 'architecture'>` (ImagesView continues to compile).
- [x] 4.3 `frontend/src/components/scans/ImageScanTable.vue` (new): props `items: ImageScanOverviewView[]`, `loading: boolean`; emits `history(image)` and `scan(image)`.
  - Columns: Reference, Architecture, Source badge, Last scan (`JobStatusBadge` or `neverScanned`), Started (`TimestampCell`), Duration (`formatScanDuration`), Scans (count), Actions (History, Scan now).
  - `FAILED` rows render `ScanDiagnostics` truncated under the badge.
- [x] 4.4 `frontend/src/views/VulnerabilitiesView.vue`:
  - Wrap the page in `Tabs`/`TabsList`/`TabsTrigger`/`TabsContent`; Findings content moves into its tab untouched (search block, alerts, table, empty state, detail sheet).
  - `activeTab` from `route.query.tab` (`images` only) and write back with `router.replace` on change; `syncRouteQuery()` must preserve `tab`; `applyRouteFilters()` must ignore it.
  - Load the overview on mount when `tab=images`, otherwise on first activation.
  - `useIntervalFn(() => scans.load(), 10_000)` enabled only while `scans.hasActiveJob`; manual refresh button always available.
  - `Scan now` opens the existing `TriggerScanSheet`; after a successful queue, refresh both `scans.load()` and `findings.load()`.
  - Acceptance: Findings deep links (`severity`, `status`, `imageId`, `q`) and behavior are unchanged.

## Phase 5: History sheet

- [x] 5.1 `frontend/src/components/scans/ImageScanHistorySheet.vue` (new): props `image: { id: number; reference: string } | null`, `open` via `defineModel`; calls `scans.loadHistory(image.id)` when opened.
  - Renders skeleton, error alert, empty state (`historyEmpty`), or the jobs table: `#id`, `JobStatusBadge`, scanners, started, duration, trigger, diagnostics (`status === 'FAILED'` destructive alert with full causes; `COMPLETED` warnings as muted text).
- [x] 5.2 Wire the sheet from `ImageScanTable` inside `VulnerabilitiesView` (`selectedImage` + `historyOpen` refs); the row action and the failure reason both open it.

## Phase 6: Tests

- [x] 6.1 `backend/src/test/java/io/tidecheck/scan/ScanExecutorTest.java`: sanitized/capped diagnostic, ANSI removal, partial failure keeps `COMPLETED`, all-fail keeps `FAILED` with cause.
- [x] 6.2 `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java` (`@Tag("integration")`): anonymous 401 for both GETs; overview with unscanned image (`lastJob: null`, `scanCount: 0`); overview picks newest job and count; history filters by image and honors limit; unknown image 404; `recoverStale()` flips `RUNNING` to `FAILED` with the restart reason.
- [x] 6.3 `frontend/tests/unit/stores.spec.ts`: scans store URLs, state, `hasActiveJob`, history reset.
- [x] 6.4 `frontend/tests/unit/views.spec.ts`: Vulnerabilities defaults to Findings; `?tab=images` renders the overview; `FAILED` row shows the reason; history action calls `/scans?imageId=`.
- [x] 6.5 `frontend/tests/unit/components-shared.spec.ts`: `ScanDiagnostics` splits causes, drops empties, truncates.
- [x] 6.6 `frontend/tests/e2e/workflows.spec.ts`: mock `/api/scans/overview` with a failed job; switch tabs, assert `FAILED` + reason, open the history sheet.

## Phase 7: Verification

- [x] 7.1 `cd backend && mvn -B verify`
- [x] 7.2 `cd backend && mvn -B verify -Pintegration` (requires Docker)
- [x] 7.3 `cd frontend && npm run typecheck`
- [x] 7.4 `cd frontend && npm run test:unit`
- [x] 7.5 `cd frontend && npm run test:e2e`
- [ ] 7.6 Manual smoke: open Vulnerabilities → Images, confirm the listing mirrors Images; queue a scan with a broken scanner binary and confirm the inline reason matches the history sheet; restart the backend mid-scan and confirm the job becomes `FAILED` with the restart reason. (Deferred locally: Docker daemon unavailable; covered by automated unit, SQLite `@QuarkusTest` integration, and Playwright E2E tests.)

## Definition of Done

- [x] All spec scenarios in `specs/scan-job-visibility/spec.md` are covered by an automated test or the manual smoke item 7.6.
- [x] `GET /api/images` and the Findings tab are behaviorally unchanged.
- [x] No Flyway migration is required; `scan_jobs` schema is untouched.
- [x] Failure reasons are readable in the table and complete in the history sheet.
- [x] No new runtime dependency was added.
