# Counter integrity: real figures, honest caps and SQL aggregates

Objective: every counter and aggregate the user sees reflects the real number, every cap is either visible or removed, and findings-scale aggregates run in SQL.
Branch (planned): `feat/counter-integrity`, stacked on `feat/scan-reliability-mcp-observability` until that branch lands - Delivery: `auto-chain` - Test runner: backend `cd backend && mvn -B test` (integration: `-Pintegration`); frontend `cd frontend && npm test && npm run typecheck`.

## Specs

S1. `/findings/summary` aggregates in SQL: severity counts via `GROUP BY`, top components via `GROUP BY` (top 25), and the total via `COUNT`, in one read transaction. No full materialization of findings in memory.

S2. The image detail charts (severity donut, scanner bars, top components) consume `/findings/summary`. The findings table stays paginated separately. No request fetches the 500-row backend maximum just to draw charts.

S3. The scan history exposes a real total from a SQL `COUNT` and pages on the server. The frontend drops `HISTORY_LIMIT = 100`; an image with more scans shows the real total and later pages are populated.

S4. `get_scan_status` returns `total` and `hasMore` alongside `jobs`, keeping the default limit of 10, so a capped list is never read as complete.

S5. Dashboard success rate and scanner activity are computed over finished jobs of the last 24 hours using `finishedAt`, and labelled "last 24h". The scan-status breakdown keeps its "recent jobs" note wherever it remains a sample.

S6. The registry catalog exposes a truncation marker (capped at 50 repositories / 20 tags per repository, 25 / 10 for Docker Hub) and the UI shows it (for example "50+"), never a silently incomplete list.

S7. Semgrep finding snippets and paths carry an explicit truncation flag and an ellipsis when cut at 500 characters.

S8. Code inventory line counting streams files without the 2 MiB per-file cap, so line totals and per-language stats are complete; any remaining guard is reported as truncated.

S9. The AI fallback `searchFindings` uses the real `total` from the payload instead of `all.length` of the first page.

## Tasks

T1 - `/findings/summary` SQL aggregate (S1) - route: inline - status: pending
T2 - Image detail charts consume the summary (S2) - blocked by: T1 - route: inline - status: pending
T3 - Scan history real total and server paging (S3) - route: inline - status: pending
T4 - Dashboard 24h window and labels (S5) - route: inline - status: pending
T5 - Honesty markers: registry catalog, `get_scan_status`, Semgrep snippet, AI fallback total (S4, S6, S7, S9) - route: inline - status: pending
T6 - Code inventory streaming line count (S8) - route: inline - status: pending

## Non-goals

- Do not change the admin password or any credentials.
- No input/security limit changes (password length, body size, archive size, concurrency bounds).
- No cosmetic-only changes (bar minimum widths, layout ellipsis).
- No redesign of the MCP tools beyond the fields named in the specs.

## Log

L1 (verbatim user request):
> @diagnosing-bugs quiero que revises todo lo relacionado con contadores y cifras que no haya nada limitando la cantidad o algo asi, que refleje las cifras reales si tiene dudas o preguntas indicamelo

L2 (grilling decisions, accepted): scope A+C; dashboard uses a 24h window; health stays "last 20 jobs" but labelled; new feature; policy (a) - findings-scale aggregates in SQL, bounded page lists in memory, presentation in the client, dedupe in SQL; registry catalog marked now and paginated in its own ticket; Semgrep snippet marked; inventory counts by streaming; history total and server paging; detail charts consume the summary; `get_scan_status` gets total/hasMore; AI fallback uses the payload total; 6 tickets; start with T1, parallel T3/T4/T5/T6, T2 after T1; delivery strategy `auto-chain`.

Notes:
- Audit evidence (explorer + parent spot checks): scan history total is the fetched slice size; image detail charts are built from the 500-row maximum while a comment claims they are not limited; dashboard success rate and scanner activity use the 5 most recent jobs; `get_scan_health` uses 20; registry catalog is capped without a marker; `get_scan_status` has no total; Semgrep snippets are cut without a marker; code inventory counts only 2 MiB per file; the AI fallback reports `all.length`.
- Branch is stacked on the scan-reliability branch until it lands; `auto-chain` slices the PRs when publishing.

L3 (outcome, 2026-12-12): all six tickets implemented and merged on `feat/counter-integrity` under `auto-chain`. T1 summary SQL aggregate, T2 detail charts consume the summary (with a real per-scanner GROUP BY), T3 scan history server paging with a COUNT total, T4 dashboard 24h finished-job window, T5 honesty markers (registry catalog, `get_scan_status` total/hasMore, Semgrep snippet, AI fallback total), T6 streaming inventory line count. Final verification on the integration tip: backend `mvn -B clean test` 397 tests, 0 failures; frontend `npm test` 162 tests and `vue-tsc` clean. A stale compiled spike class in `target/` produced one false failure that a clean build disproved. Credentials were not touched (`admin/admin` unchanged by explicit instruction). Push, PR and merge remain the user's decision.

L4 (2026-12-12): the three residual proposals were applied at the user's request - image detail cards now read the SQL summary (`ignored=false`), Semgrep snippets keep up to 16 KiB and paths up to 2 KiB (the DB column was already `text`), and the registry tags endpoint reports truncation with an `N+` marker. Commit `f73a362`. Verification: backend `mvn -B clean test` 399 tests, frontend 162 tests, `vue-tsc` clean.
