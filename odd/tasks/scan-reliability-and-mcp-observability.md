# Scan reliability, concurrency control and MCP observability

Objective: stop silent scan data loss, make scan concurrency adjustable, and make MCP/UI aggregates trustworthy and richer.
Branch (planned): `feat/scan-reliability-mcp-observability` - Delivery: `ask-on-risk` - Test runner: backend `cd backend && mvn -B test` (integration: `-Pintegration`); frontend `cd frontend && npm test && npm run typecheck`.

## Specs

S1. A scan job never stays `RUNNING` after its scanner processes finish. If findings persistence fails, the job transitions to `FAILED` with the error message and the scanner result count, and stale `RUNNING` jobs older than a configurable timeout are recovered to `FAILED` with a diagnostic note.

S2. Findings persistence is resilient to SQLite contention: the writer retries on `SQLITE_BUSY` with bounded backoff, the SQLite connection sets `busy_timeout` and WAL, and no findings are silently dropped. If retries are exhausted, the job ends `FAILED` (S1) instead of losing the batch.

S3. Scanner cache access is serialized (or per-job isolated) so concurrent scans never collide on the trivy cache/DB. A scanner that exits non-zero is recorded as `FAILED` in scanner activity, not `COMPLETED`; a job that ran at least one failed scanner and at least one successful scanner is `PARTIAL`, and `partial` is derived, never stored inconsistently with `status`.

S4. Scan worker concurrency is adjustable at runtime: `tidecheck.scan.max-concurrent-jobs` remains the environment default, an `AppSetting` overrides it, the Settings UI exposes `Scan concurrency` (1-N, effective value, pending queue), and MCP exposes `get_scan_settings` / `update_scan_settings({ maxConcurrentScans })`.

S5. MCP dashboard severity slices report `percent` relative to the total findings (summing to ~100), matching what the UI already renders; `SeveritySlice` carries count and percent from one calculation.

S6. Dashboard and MCP expose a distinct "current findings" aggregate per image (latest completed scan, deduplicated by image + vulnId + component) alongside the raw row total, and label which one each number is, so `openFindings` is not mistaken for distinct vulnerabilities.

S7. The Images page never shows a previous scan's counts as if they belonged to a running scan: a `RUNNING` scan shows the previous counts labelled as stale, and the filter chips (ALL/SUCCESS/FAILING/NEVER SCANNED) plus RUNNING/PARTIAL buckets sum to the image total.

S8. The Vulnerabilities page severity summary and "Top affected components" are computed over the full filtered result set, not the current page, and pagination is reflected in the summary label.

S9. `search_findings` supports pagination (`offset`/cursor), multiple severities, exact `vulnId`, `hasFix`, and a date range, while keeping the current filters and the declared total.

S10. New read-only MCP tools: `get_finding_detail(findingId)` (CVSS/EPSS/KEV/fixed version/sources), `compare_scans(jobA, jobB)` (new/fixed/persistent), `get_scan_health()` (stuck jobs, persistence errors, failing scanners), `export_findings(format: json|csv|sarif|cyclonedx)`, `list_ignored`/triage history, and `get_image_inventory` (SBOM from syft when available).

S11. Image `sizeBytes` is either populated from the registry/fetch metadata and shown in the Images table, or the Size column is removed; a permanent em dash is not acceptable.

S12. Logs and error messages surfaced by MCP are not silently truncated: `inspect_scan_logs` supports `tail` and level filtering, and `errorMessage` carries an explicit truncation marker with the full text available on request.

## Tasks

T1 - Stuck-job recovery + FAILED transition on persistence error (S1) - route: delegated (implement-spec) - status: done - commit 5561f88 (merged 35b0393)
T2 - SQLite writer resilience: busy_timeout/WAL, retry with backoff, no silent drop (S2) - route: delegated (implement-spec) - status: in-progress - worktree ticket/02-durable-findings-writes
T3 - Serialize/isolate trivy cache; scanner FAILED accounting and derived PARTIAL (S3) - route: inline - status: pending
T4 - Runtime scan concurrency: AppSetting + Settings UI + `get_scan_settings`/`update_scan_settings` (S4) - route: inline - status: pending
T5 - Fix MCP severity percentages (S5) - route: inline - status: pending
T6 - Distinct current-findings aggregate per image in dashboard/MCP (S6) - route: inline - status: pending
T7 - Images page staleness label and filter buckets that sum (S7) - route: inline - status: pending
T8 - Vulnerabilities page summary over full result set (S8) - route: inline - status: pending
T9 - `search_findings` filters and pagination (S9) - route: inline - status: pending
T10 - New MCP tools batch 1: `get_finding_detail`, `compare_scans`, `get_scan_health` (S10) - route: inline - status: pending
T11 - New MCP tools batch 2: `export_findings`, triage history, image inventory (S10) - route: inline - status: pending
T12 - Image size: populate or remove the column (S11) - route: inline - status: pending
T13 - Log tail/filter and explicit truncation marker (S12) - route: inline - status: pending

## Non-goals

- Do not change the admin password or any credentials; the default `admin/admin` stays as-is by explicit user instruction.
- No new scanner engines; no auth model changes; no native review or delivery automation.

## Log

L1 (verbatim user request):
> No cambiar la password y crea una planificacion ODD para abordar esto

Context L1 refers to: the scan review (two jobs stuck RUNNING with `SQLITE_BUSY`, trivy cache lock failures, `openFindings` double counting, dashboard/MCP inconsistencies) and the browser review of `http://homelab.internal/tidecheck` (stale counts on RUNNING images, filter buckets not summing, page-scoped severity summary, empty Size column), plus the proposal to expose scan worker concurrency.

L2 (constraint): password change is explicitly out of scope. Recorded in Non-goals; do not execute it.

Notes:
- Existing anchor: `ScanExecutor` already reads `tidecheck.scan.max-concurrent-jobs` (default 5) and claims queued jobs; S4 exposes that value instead of adding a new scheduler.
- Existing anchor: `DashboardCharts` / `SeveritySlice` produce the max-relative percentages; the UI computes totals correctly, so S5 is a backend payload fix.
- Existing anchor: `odd/tasks/runtime-datasource-selection.md` concluded one build per database; SQLite is a supported datasource, so S2 targets SQLite-specific contention rather than replacing it.
- The plan is not yet authorized for implementation; each task starts with RED evidence when it is picked up.

L3 (outcome, 2026-12-11): implemented under the implement-spec workflow on `feat/scan-reliability-mcp-observability`. All 15 tickets (01-15) were implemented, merged and verified; a two-axis code review (Standards + Spec) ran on the 35+ commit branch and its corrections were applied in one batch (`fix(scan): count non-zero scanner exits as failed and apply review corrections`, integration `1067991`). Evidence per ticket lives in its merge commit. Final verification on the integration tip: backend `mvn -B test` 386 tests, 0 failures; frontend `npm test` 157 tests, `vue-tsc` clean. Known gaps recorded honestly: triage history is unavailable (no event table; tool reports `historyAvailable=false`), the Postgres V3 migration was never executed (no Docker/Postgres in this environment; SQLite path is covered by SqliteSchemaMigrationTest), `export_findings` does not include fixedVersion, and some filters aggregate in memory over the unpaginated DB result set. Credentials were not touched (`admin/admin` unchanged by explicit instruction). Delivery (push/PR/merge) remains the user's decision.
