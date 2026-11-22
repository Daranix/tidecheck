# Design: Administrator-managed AI provider, settings area, and per-finding AI explanations

## Technical Approach

Four vertical slices, backend first because every frontend type depends on a response shape:

1. **Roles** — `users.role` + role resolution in `SessionFilter` + `@AdminOnly` name-binding filter.
2. **Settings** — `app_settings` table, `SettingsService` with a closed key registry, `SettingsResource`.
3. **AI transport** — `UpstreamAiClient`, `AiProxyResource` (SSE passthrough), `FindingExplanationService`.
4. **SPA** — settings store/view, sidebar + route gating, chat rewired to the proxy, explain affordance.

The chat keeps its client-side agent loop. Only the model call crosses the backend, because the tools are thin wrappers over Pinia stores and REST calls that already exist in the browser.

## Architecture Decisions

| Option | Tradeoff | Decision | Rationale |
|---|---|---|---|
| Reuse `users.role` from `user-accounts-and-sso` (vs introducing a duplicate migration) | Depends on `V8`/`V3` schema | ✅ reuse `V8`/`V3` + `V9`/`V4` | `user-accounts-and-sso` retains PostgreSQL `V8__user_accounts_and_sso.sql` and SQLite `V3__user_accounts_and_sso.sql` (`users.role`, `ADMIN`/`MEMBER`, backfill `ADMIN`); `ai-provider-settings` coordinates on `V9__app_settings.sql` / `V4__app_settings.sql` and reuses `users.role`. |
| Gate admin writes with `@RolesAllowed` (vs a `@NameBinding` filter) | One more class | ✅ `@AdminOnly` filter | Quarkus enforces `@RolesAllowed` against its own `SecurityIdentity`; this app authenticates with a hand-rolled JAX-RS `SecurityContext`, so `@RolesAllowed` would reject valid admins. |
| Key/value `app_settings` (vs a typed single-row table) | Validation lives in code | ✅ key/value | New settings do not need a migration; a closed `SettingKey` enum keeps the API from accepting arbitrary keys. |
| Store the provider key in the DB (vs keep it in `localStorage`) | Plaintext at rest | ✅ DB, masked | The requirement is administrator control; a browser-stored key cannot be admin-scoped. DB access is already root-equivalent, so encryption is a follow-up, not a blocker. |
| Proxy only `chat/completions` (vs proxy the whole agent loop) | Model call crosses one extra hop | ✅ proxy the call | The tools need browser state (`useImagesStore`, `useSchedulesStore`); moving them server-side would duplicate the REST surface and the session handling. |
| Pin the model server-side (vs trust the client `model` field) | Users cannot switch models per chat | ✅ pin | Prevents cost abuse and "why does this model behave differently" drift; the admin chooses the model once. |
| Three provider modes `none`/`builtin`/`openai-compatible` (vs a boolean "enabled") | One extra enum | ✅ three modes | `none` hides the feature, `builtin` keeps the shipped deterministic agent, `openai-compatible` covers OpenAI/Ollama/vLLM/LM Studio. A boolean cannot express "configured but offline". |
| Dedicated `POST /api/findings/{id}/explain` (vs reusing the chat proxy) | New endpoint + prompt code | ✅ dedicated | The client cannot inject prompt text, so the endpoint cannot be abused as a generic LLM relay; the prompt lives with the domain data. |
| Session-only explanation cache (vs a `finding_explanations` table) | Re-generating costs tokens after reload | ✅ session cache | Keeps the change migration-light and reversible; persistence can be added once usage is known. |
| Read settings inside `authGuard` (vs a second bootstrap request in `AppShell`) | Guard does one more await | ✅ guard | The guard already awaits `auth.initialize()`; loading settings there guarantees the sidebar and `requiresAi` decision are correct on first paint. |
| Fail closed while settings load (vs assume AI is on) | Brief missing menu item | ✅ fail closed | A flash of an unavailable feature is worse than a menu item appearing a beat late. |

### Migration coordination (resolved)

`user-accounts-and-sso` retains PostgreSQL `V8__user_accounts_and_sso.sql` and SQLite `V3__user_accounts_and_sso.sql` (including `users.role` with `ADMIN`/`MEMBER` and the `ADMIN` backfill for pre-existing operators). `ai-provider-settings` reuses `users.role` and coordinates its `app_settings` migration onto PostgreSQL `V9__app_settings.sql` and SQLite `V4__app_settings.sql`.

## Data Model

```sql
-- PostgreSQL V9__app_settings.sql / SQLite V4__app_settings.sql
-- Reuses users.role ('ADMIN' | 'MEMBER') defined in user-accounts-and-sso (V8 / V3).

CREATE TABLE app_settings (
    setting_key  VARCHAR(120) PRIMARY KEY,
    setting_value TEXT NOT NULL,
    updated_at   TIMESTAMP NOT NULL,
    updated_by   VARCHAR(120)
);
```

- `users.role` (added by `V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql`) uses `@Enumerated(EnumType.STRING)` with `User.Role { ADMIN, MEMBER }` and backfills existing operators as `ADMIN`.
- `app_settings` is a closed registry. Reads tolerate missing rows (defaults in code); writes validate against `SettingKey` and reject unknown keys with `400`.
- SQLite `V4__app_settings.sql` creates only the independent `app_settings` table; the `users` table rebuild and `role` column live in SQLite `V3__user_accounts_and_sso.sql`.

## Settings Registry

| Key | Type | Default | Validation | Consumer |
|---|---|---|---|---|
| `scan.defaultScanners` | CSV of scanner names | `trivy,grype` | non-empty subset of `SUPPORTED_SCANNERS` | `TriggerScanSheet`, `ScheduleFormSheet` |
| `ai.provider.mode` | enum | `none` | `none`\|`builtin`\|`openai-compatible` | capability, proxy, explanation |
| `ai.provider.endpoint` | string | `""` | `http(s)://…` when mode is `openai-compatible` | proxy, explanation |
| `ai.provider.modelId` | string | `""` | non-blank when mode is `openai-compatible` | proxy (pinned), explanation |
| `ai.provider.apiKey` | secret | `""` | free text; write-only | proxy, explanation |
| `ai.provider.reasoningEffort` | enum | `medium` | `low`\|`medium`\|`high` | chat transport |
| `ai.provider.requireConfirmation` | boolean | `false` | boolean | chat transport |

Rules:

- `mode = none` clears nothing; switching back to `openai-compatible` restores the stored endpoint/model/key.
- `mode = builtin` ignores endpoint/model/key.
- The API key is only written when the request includes `apiKey`; `clearApiKey: true` deletes it; omitting both leaves it untouched. The read model exposes `apiKeyConfigured: boolean`.
- Endpoint is normalized (trailing slash trimmed) and stored without the `/chat/completions` suffix.

## API Contracts

### `GET /api/settings` — any authenticated session

```json
{
  "general": { "defaultScanners": ["trivy", "grype"] },
  "ai": {
    "mode": "openai-compatible",
    "endpoint": "https://api.example.com/v1",
    "endpointHost": "api.example.com",
    "modelId": "gpt-4o-mini",
    "apiKeyConfigured": true,
    "reasoningEffort": "medium",
    "requireConfirmation": false
  },
  "capabilities": { "aiChat": true, "findingExplanation": true },
  "updatedBy": "admin",
  "updatedAt": "2026-11-22T10:00:00Z"
}
```

`apiKey` is never present. `capabilities.aiChat === (ai.mode !== "none")`; `findingExplanation` mirrors it.

### `PUT /api/settings/general` — `ADMIN`

Request `{ "defaultScanners": ["trivy"] }` → `200` with the fresh read model. Empty list → `400 {"error":"at least one scanner is required","fields":{"defaultScanners":"…"}}`.

### `PUT /api/settings/ai` — `ADMIN`

Request:

```json
{
  "mode": "openai-compatible",
  "endpoint": "https://api.example.com/v1",
  "modelId": "gpt-4o-mini",
  "apiKey": "sk-…",
  "clearApiKey": false,
  "reasoningEffort": "medium",
  "requireConfirmation": false
}
```

Validation: `mode=openai-compatible` requires an `http(s)` endpoint and a non-blank model. Errors use the existing `ApiExceptionMapper` field shape.

### `POST /api/settings/ai/test` — `ADMIN`

Uses the stored (or supplied) config to call `GET {endpoint}/models` with a 5s timeout. Returns `{ "ok": true, "latencyMs": 132 }` or `{ "ok": false, "error": "upstream returned 401" }` with `200` (a failed test is a valid result, not a server error). The key is never echoed.

### `POST /api/ai/chat/completions` — any authenticated session

- `409 {"error":"ai provider is not configured"}` when `mode = none`.
- Forwards to `{endpoint}/chat/completions` with `Authorization: Bearer <stored key>`.
- Overwrites `model` with the configured model, forces `stream: true`, drops any client `Authorization` header, and caps the request body at 1 MiB.
- Streams the upstream body unchanged with `Content-Type: text/event-stream`, `Cache-Control: no-cache`, `X-Accel-Buffering: no`.
- Upstream failure before the first byte → `502 {"error":"ai provider request failed"}`; mid-stream failure closes the stream (the client surfaces a truncated response).

### `POST /api/findings/{id}/explain` — any authenticated session

- `404 {"error":"finding not found"}`, `409 {"error":"ai provider is not configured"}`.
- No request body. The server loads the finding, its scan job, and the image reference, then sends a fixed prompt.
- Response `200 text/plain; charset=utf-8`, chunked: raw deltas of the assistant message.
- Prompt (server-owned, not client-supplied):

```
System: You are a container security analyst. Explain one finding from a scanner report.
Use ONLY the supplied fields. Do not invent CVSS scores, exploit availability, or advisory text.
If the scanner detail is insufficient, say what is missing. Structure: what it is, why it matters,
how it is exploited in practice (general terms), and the concrete remediation for this image.
Keep it under 250 words. Plain text, no markdown headings.

User: image=nginx:1.25 (amd64); scanner=trivy; vulnId=CVE-2023-1234;
component=openssl@3.0.8; severity=HIGH; status=OPEN; detail=<finding.detail>
```

## Data Flow

```
login ──> AuthResource ──> SessionFilter ──> users.role ──> SecurityContext + request property
                                          │
SettingsView (ADMIN) ── PUT /api/settings/ai ──> SettingsResource ──> SettingsService ──> app_settings
                                          │
any authenticated ── GET /api/settings ────┘   (secrets masked, capabilities derived)

SidebarContent / router.guard / AiChatView
        │  reads capabilities.aiChat from useSettingsStore
        v
AiChatView ── useChat ── createOpenAICompatible({ baseURL: '/api/ai' })
        │                        │
        │                        v
        │              AiProxyResource ──> UpstreamAiClient ──> provider (SSE)
        │
        └─ tools ──> existing REST (/api/images, /api/scans, /api/schedules)

FindingDetailSheet / findings table
        │  POST /api/findings/{id}/explain (raw fetch + ReadableStream)
        v
FindingResource ──> FindingExplanationService ──> UpstreamAiClient ──> provider ──> text/plain deltas
```

## File Changes

| File | Action | Purpose |
|---|---|---|
| `backend/src/main/resources/db/migration/postgresql/V9__app_settings.sql` | Create | `app_settings` (reuses `users.role` from `V8__user_accounts_and_sso.sql`) |
| `backend/src/main/resources/db/migration/sqlite/V4__app_settings.sql` | Create | Same schema for the dev profile (reuses `users.role` from `V3__user_accounts_and_sso.sql`) |
| `backend/src/main/java/io/tidecheck/domain/User.java` | Modify | `Role` enum + `role` column |
| `backend/src/main/java/io/tidecheck/domain/AppSetting.java` | Create | Panache entity for `app_settings` |
| `backend/src/main/java/io/tidecheck/security/UserService.java` | Modify | `roleOf(username)`, `createUser` defaults `MEMBER`, bootstrap `ADMIN` |
| `backend/src/main/java/io/tidecheck/security/SessionFilter.java` | Modify | Resolve role, expose `isUserInRole`, set request property |
| `backend/src/main/java/io/tidecheck/security/AdminOnly.java`, `AdminOnlyFilter.java` | Create | Name-binding admin gate (`403`) |
| `backend/src/main/java/io/tidecheck/security/AuthResource.java` | Modify | `role` in `/me` and login responses |
| `backend/src/main/java/io/tidecheck/settings/SettingKey.java`, `SettingsService.java`, `AiProviderMode.java`, `SettingsView.java` | Create | Registry, typed accessors, defaults, validation, read model |
| `backend/src/main/java/io/tidecheck/api/SettingsResource.java` | Create | `GET /api/settings`, `PUT /general`, `PUT /ai`, `POST /ai/test` |
| `backend/src/main/java/io/tidecheck/ai/UpstreamAiClient.java` | Create | JDK `HttpClient` streaming helper, timeouts, sanitized errors |
| `backend/src/main/java/io/tidecheck/ai/AiProxyResource.java` | Create | `POST /api/ai/chat/completions` SSE passthrough |
| `backend/src/main/java/io/tidecheck/ai/FindingExplanationService.java` | Create | Prompt building + delta streaming |
| `backend/src/main/java/io/tidecheck/api/FindingResource.java` | Modify | `POST /{id}/explain` |
| `frontend/src/api/types.ts` | Modify | `Role`, `AppSettingsView`, `AiProviderSettingsView` |
| `frontend/src/stores/settings.ts` | Create | Load, `ensureLoaded`, `isAdmin`, `aiChatAvailable`, admin mutations |
| `frontend/src/stores/auth.ts` | Modify | `role`, `isAdmin` |
| `frontend/src/router/index.ts`, `router/guard.ts` | Modify | `/settings`, `requiresAi` meta, settings bootstrap, redirect |
| `frontend/src/layouts/AppShell.vue` | Modify | Load settings for the sidebar |
| `frontend/src/components/layout/SidebarContent.vue` | Modify | Computed navigation (hide AI Chat, add Settings) |
| `frontend/src/views/SettingsView.vue` | Create | Sectioned settings page |
| `frontend/src/components/settings/GeneralSettingsCard.vue` | Create | Default scanners, admin-only |
| `frontend/src/components/settings/AiProviderSettingsCard.vue` | Create | Mode/endpoint/model/key form, test button, masked key state |
| `frontend/src/components/settings/AppearanceSettingsCard.vue` | Create | Reuses `ThemeToggle` + `LocaleSelector` |
| `frontend/src/lib/ai/types.ts` | Modify | `AiRuntimeConfig` (model, effort, mode), remove endpoint/key |
| `frontend/src/lib/ai/agentTransport.ts` | Modify | Proxy base URL, server-pinned model |
| `frontend/src/stores/aiChat.ts` | Modify | Remove `localStorage` config, derive runtime config from settings |
| `frontend/src/views/AiChatView.vue` | Modify | Remove config dialog/button, guard, badge from settings |
| `frontend/src/components/ai-elements/AiEndpointConfigDialog.vue`, `AiModelSelector.vue` | Delete | Superseded by settings; model is admin-pinned |
| `frontend/src/components/ai-elements/AiPromptInput.vue` | Modify | Drop the model selector slot |
| `frontend/src/components/vulnerabilities/FindingExplanationPanel.vue` | Create | Streaming text, stop/regenerate, error, AI label |
| `frontend/src/components/vulnerabilities/FindingDetailSheet.vue` | Modify | Render the panel |
| `frontend/src/stores/findings.ts` | Modify | `explain(id)`, per-session cache, abort |
| `frontend/src/views/VulnerabilitiesView.vue`, `ImageDetailView.vue` | Modify | Explain row action + capability wiring |
| `frontend/src/i18n/schema.ts`, `locales/en.ts`, `locales/es.ts` | Modify | `nav.settings`, `settings.*`, `aiChat.*`, `findings.explain*` |
| `backend/src/test/java/io/tidecheck/` | Modify/New | Role gate, settings, proxy, explanation |
| `frontend/tests/unit/*`, `frontend/tests/e2e/workflows.spec.ts` | Modify/New | Store, view, nav gating, explain, e2e |
| `docs/configuration.md`, `README.md`, `openspec/config.yaml` | Modify | Document roles/settings; refresh stale ODD context |

## Migration Strategy

- PostgreSQL `V9__app_settings.sql` and SQLite `V4__app_settings.sql` are strictly additive: one new `app_settings` table.
- `users.role` and its `ADMIN` backfill for pre-existing operators live in `user-accounts-and-sso` (`V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql`) and are reused directly here.
- The SQLite profile is real (`quarkus.quartz.store-type=ram`), so the migration is exercised by `mvn quarkus:dev` and by the sqlite test profile.

## Security Notes

- The provider key never crosses the HTTP boundary outwards. It is read by `SettingsService` and used only inside `UpstreamAiClient`.
- `SettingsResource` never returns the key; error messages from upstream are mapped to fixed strings, and the upstream response body is not echoed.
- `AiProxyResource` ignores the client `model` and `Authorization`, caps the body, and forwards only to the configured endpoint. Endpoint changes require `ADMIN`.
- Admin gating is enforced on the server (`@AdminOnly`) and reflected in the UI; the UI is never the gate.
- Explanations are rendered as text (no HTML/markdown injection) and labelled as AI-generated.

## Testing Strategy

- **Backend unit/integration** (`mvn -B verify`, `-Pintegration` for PostgreSQL): role resolution, bootstrap admin, `403` for member writes, settings validation/masking/round-trip, proxy `409`/pinning/key injection against a JDK `HttpServer` fake upstream, explanation `404`/`409`/streamed body.
- **Frontend unit** (`npm run test:unit`): settings store URLs/mutations, sidebar hides AI Chat when `mode=none`, guard redirect, settings view admin vs member, chat transport posts to `/ai/chat/completions`, explanation store streams and caches.
- **E2E** (`npm run test:e2e`, mocked API): configure a provider in settings, AI Chat appears in the sidebar, open it, explain a finding and assert the streamed text.

## Open Questions

None blocking. The roles fork is recorded above; persistence of explanations and key encryption are explicitly deferred with their trade-offs documented.
