# Scan executor resilience: non-blocking queue, supersede and busy retries

Objective: one stuck or relaunched scan never starves the queue, scan-job writes survive SQLite contention, a re-scan supersedes the previous one for the same image, and Swagger UI loads through the subpath proxy.
Branch (planned): `feat/scan-executor-resilience` (from `main`) - Delivery: `auto-chain` - Test runner: backend `cd backend && mvn -B test` (integration: `-Pintegration`); frontend `cd frontend && npm test && npm run typecheck`.

## Specs

S1. A hung RUNNING job does not block the queue. `processQueuedJobs` never joins indefinitely on the Quartz thread: it keeps up to `maxConcurrentScans` jobs in flight and claims a new one whenever a slot frees. A batch of one job never leaves the other slots idle.

S2. The stale timeout is a safety net, not the unblocker: it is configurable with a shorter default (30 minutes proposed), still marks the job FAILED with a `stale:` note, and no longer has to wait two hours for the queue to move.

S3. `scan_jobs` writes (enqueue, claim, finish) retry on `SQLITE_BUSY` with the same bounded backoff as findings. A final failure returns a clear error and never leaves a half-written job.

S4. Re-launching a scan for the same `image_id` supersedes the previous one atomically: a QUEUED job is cancelled before running, a RUNNING job is cancelled (cooperative flag + worker interrupt + `destroyForcibly` of the scanner process, releasing the process lock), and its incomplete findings are removed. Two simultaneous re-launches cannot cancel each other.

S5. The superseded state is persisted as `CANCELLED`: an additive migration in BOTH dialects (postgresql and sqlite) widens the `scan_jobs.status` check, and the UI/MCP show it. Aggregates count it neither as success nor as failure.

S6. `/q/` in nginx uses `proxy_http_version 1.1` and `proxy_buffering off` like `/api/`, so large Swagger UI assets are served complete (the current transport truncates the 1.5 MB bundle while Content-Length stays correct).

## Tasks

T1 - Non-blocking scan executor with in-flight slots (S1) - route: inline - status: pending
T2 - Shorter configurable stale timeout (S2) - blocked by: T1 - route: inline - status: pending
T3 - SQLITE_BUSY retry for scan_jobs writes (S3) - route: inline - status: pending
T4 - Supersede on re-launch with CANCELLED status and dual-dialect migration (S4, S5) - blocked by: T1, T3 - route: inline - status: pending
T5 - nginx /q/ proxy directives for Swagger UI (S6) - route: inline - status: pending

## Non-goals

- Do not change the admin password or any credentials.
- No new scanner engines and no auth model changes.
- No redesign of the findings model.

## Log

L1 (verbatim user request):
> Podemost ambien que si hay un scan running para una imagen y tag concreto y se vuelve a lanzar que se cancele el previo? no tiene sentido estar ejecutnaod un 2 escaneos en paralelo para una misma imagen y tag

L2 (decision): represent the superseded state as a new `CANCELLED` status with a migration in both dialects, rather than reusing FAILED.

Notes:
- Evidence from the extracted database: two jobs were RUNNING since 2026-12-10 23:31/23:32 and were only failed at 2026-12-12 14:36:35 by the stale sweep (`stale: scan job stayed RUNNING for more than PT2H`); batches of five started only afterwards. `ScanExecutionJob` is `@DisallowConcurrentExecution` and `processQueuedJobs` joins the whole batch, so one hung job starves the queue.
- Evidence from the instance log: `POST /api/scans` returned 500 with `[SQLITE_BUSY] ... insert into scan_jobs`; only findings writes had the retry seam.
- Evidence for S6: `Content-Length` 1537593 with a truncated body for `swagger-ui-bundle.js`, while 179 KB CSS and 115 KB OpenAPI arrive complete.
