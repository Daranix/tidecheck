# Feature: Unified MCP Server, Admin-Only API Keys, Async Scan Waiting, and Detailed Swagger UI
Branch: feature/integration | Delivery: ask-on-risk | Forecast: ~2,200 lines (high)
Test runners: `cd backend && mvn -B test`, `cd frontend && npm run typecheck && npm run test:unit`

## Specs

- **S1 (AI Chat Async Scan Completion & Immediate Dispatch)**: User reported: `"The operation was marked as done when should wait for response. Would be interesting to handle this better and also make external AI tools to be able to use these tools, to make a MCP, and all use that MCP?"`. Scanning tools must trigger immediate queue processing, wait for scan job completion (streaming live progress/logs), and return findings summary in the same turn so the assistant does not mark the response done prematurely while promising future results.
- **S2 (Unified Backend MCP Server)**: Expose a Streamable HTTP MCP JSON-RPC 2.0 endpoint (`/api/mcp`) implementing all TIDECHECK security tools (images, scans with wait-for-completion and progress notifications, scan status/logs, findings search & triage, schedules, repositories, dashboard summary), used by both external AI tools and the in-app AI Chat assistant (`agentTransport.ts`).
- **S3 (Admin-Only API Keys System)**: User requested: `"Also i think would be needed to make some kind of API Keys system for externals to use the MCP"` and confirmed `"Yes go ahead, the api keys only for admins"`. Provide admin-only API key creation, listing, and revocation (`/api/api-keys`), SHA-256 hashed storage (`api_keys` table in PostgreSQL and SQLite), `Bearer tc_...` / `X-API-Key` authentication in `SessionFilter`, and an admin-only management UI with copyable MCP client configuration.
- **S4 (Detailed Swagger & Left Sidebar "API Documentation")**: User requested: `"Additional to this, enable a detailed swagger, to be able to shown, add a option menu at the left side \"API Documentation\" to show this swagger"`. Enable `quarkus-smallrye-openapi` and Swagger UI (`/q/openapi`, `/q/swagger-ui`), annotate REST endpoints and security schemes, allow same-origin iframe embedding for `/q/swagger-ui`, and add an `"API Documentation"` navigation item in the left sidebar linking to an in-app documentation view.

## Tasks

- T1 | S1, S3 | route: inline | status: done | verify: `mvn -B verify` (146/146 unit) + SQLite `@QuarkusTest` (18/18)
- T2 | S1, S2, S4 | route: inline | status: done | verify: `McpResourceTest` (3/3), `SpaRoutingFilterTest` (2/2), SQLite `@QuarkusTest` (`/api/mcp`, `/q/openapi`, `/q/swagger-ui/`)
- T3 | S1, S2, S3, S4 | route: inline | status: done | verify: `npm run typecheck` (0), `npm run test:unit` (17 files / 100 tests), `npm run build` (0)
- T4 | S1, S2, S3, S4 | route: inline | status: done | verify: all backend unit (`146`), backend SQLite integration (`18`), and frontend unit (`100`) suites green

## Log

- **L1 (2026-11-22)**: User prompt: `"The operation was marked as done when should wait for response. Would be interesting to handle this better and also make external AI tools to be able to use these tools, to make a MCP, and all use that MCP?\n\nAlso i think would be needed to make some kind of API Keys system for externals to use the MCP\n\nAdditional to this, enable a detailed swagger, to be able to shown, add a option menu at the left side \"API Documentation\" to show this swagger"` -> clarified: `"Yes go ahead, the api keys only for admins"`.
- **L2 (2026-11-22)**: Root cause verified in `agentTransport.ts` (`triggerImageScan` returned immediately on `QUEUED` with no wait/findings tool) and `ScanJobService` (new jobs waited for the 30s Quartz polling interval). Starting T1.
- **L3 (2026-11-22)**: Completed T1–T4 inline. Observed passing verification after final edits: `cd backend && mvn -B verify` (`146` unit tests passed), `cd backend && mvn -B test -Dtest=ApiIntegrationTest,OidcFlowIntegrationTest -Dquarkus.test.profile=sqlite -Dtest.excludedGroups=none -Dtest.excludes=none` (`18` integration tests passed across `ApiIntegrationTest` and `OidcFlowIntegrationTest`), and `cd frontend && npm run typecheck && npm run test:unit && npm run build` (`17` files / `100` unit tests passed, Vite build succeeded). Risk: item 2 (security: admin-only API key authentication and role checks in `SessionFilter`, `ApiKeyService`, `ApiKeyResource`) & item 5 (new dependency `quarkus-smallrye-openapi`). Note: PostgreSQL `-Pintegration` and Playwright E2E were not re-run in this session.
