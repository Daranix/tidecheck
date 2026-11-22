# Proposal: Administrator-managed AI provider, settings area, and per-finding AI explanations

## Intent

- The AI Chat feature currently configures itself **per browser**: `frontend/src/stores/aiChat.ts:19` stores `tidecheck.ai.config` in `localStorage`, `persistConfig` (`aiChat.ts:68-77`) writes the provider endpoint **and API key** there, and `agentTransport.ts:107-117` calls the provider directly from the browser with that key. There is no administrator control, no audit trail, and any operator can point the assistant at any endpoint.
- There is **no settings area** at all: theme and locale live in `localStorage`, and the only backend-managed configuration is `application.properties` + bootstrap env vars.
- There is **no role model**: `backend/src/main/java/io/tidecheck/domain/User.java` has only `username`/`passwordHash`, and `SessionFilter`'s `SecurityContext.isUserInRole()` always returns `false` (`SessionFilter.java:70-72`). `GET /api/auth/me` returns `{"username": ...}` only (`AuthResource.java:36-38`).
- AI Chat is **always** in the sidebar (`SidebarContent.vue:32-39`) and always routable (`router/index.ts:67-72`), even when no provider is configured and only the deterministic built-in agent is reachable.
- Findings expose only the raw scanner text (`FindingDetailSheet.vue:106-111`, `finding.detail`). There is no way to ask "what does this CVE actually mean for me, and what do I do about it?".
- **Requested**: a Settings area for general configuration, with the AI provider editable **only by administrators**; hide AI Chat from the left menu when no provider is configured; when a provider is configured, offer an AI explanation next to every CVE.

## Scope

### In Scope

- Minimal **role model** (`ADMIN` / `MEMBER`) reusing `users.role` (backfilled `ADMIN` for pre-existing operators, bootstrap account `ADMIN`) introduced by `user-accounts-and-sso` (`V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql`), with role returned by `/api/auth/me` and `POST /api/auth/login` and an admin gate for settings writes.
- `app_settings` persistence with a typed `SettingsService` (key registry, defaults, validation) and an admin-audit stamp (`updated_by`, `updated_at`).
- Settings API: `GET /api/settings` (any authenticated session, **secrets masked**), `PUT /api/settings/general` (admin), `PUT /api/settings/ai` (admin), `POST /api/settings/ai/test` (admin).
- AI provider modes: `none` (feature off), `builtin` (the deterministic local agent already shipped), `openai-compatible` (endpoint + model + optional key).
- **Server-side provider secret**: the API key is write-only, never returned, and never reaches the browser.
- Streaming proxy `POST /api/ai/chat/completions` so the chat keeps its client-side agent loop while the provider call, key injection, and model pinning happen on the server.
- Settings UI at `/settings`: General (default scanners for manual scans), AI Provider (admin form + connection test), Appearance (reuses the existing theme/locale controls), About (read-only deployment facts).
- Sidebar and route gating of AI Chat based on the `aiChat` capability; deep links redirect to the dashboard when the provider is disabled.
- AI Chat rewired to the proxy; the per-user endpoint dialog is removed.
- Per-finding AI explanation: `POST /api/findings/{id}/explain` streaming plain text, plus an "Explain" affordance in the findings table and the finding detail sheet (Vulnerabilities **and** Image Detail).
- i18n keys in `en`, `es`, and `MessageSchema`; backend, unit, and e2e tests; `docs/configuration.md` and README updates.

### Out of Scope

- Full RBAC on existing areas: images, repositories, scans, and schedules stay available to any authenticated operator. Only settings writes are role-gated.
- The user-management UI, self-service password change, account status, and OIDC SSO — all owned by the pending `user-accounts-and-sso` change.
- Multiple providers, per-user provider keys, per-user model choice, model fallback chains, or provider-specific SDKs.
- Server-side tool execution: the chat tools (`registerImage`, `triggerImageScan`, schedules) keep running in the browser, because they depend on Pinia store state.
- Persisting explanations in the database; v1 caches them per browser session only.
- Encryption at rest for the provider key (documented as deferred; see Risks).
- Rate limiting, token budgets, or cost caps for AI usage.
- Env-var seeding of AI settings (configuration lives in the database, managed from the UI).
- Streaming the *assistant* tool loop through the backend (only the model call is proxied).

## Capabilities

### New Capabilities

- `admin-roles`: the `ADMIN`/`MEMBER` role model, bootstrap/backfill rules, role in the session payload, and the admin-only gate for settings writes.
- `settings`: the persisted settings read model, general settings, the `/settings` area, and the rule that every authenticated operator can view but only administrators can change.
- `ai-provider`: provider modes, secret handling, the `aiChat` availability capability, sidebar/route gating, the streaming completion proxy, and the admin connection test.
- `finding-explanation`: the per-finding explanation endpoint, its server-built prompt, the streamed UI affordance, and its advisory/no-side-effect contract.

### Modified Capabilities

- None. AI Chat has no spec today, so `ai-provider` records its availability rules instead of modifying an existing delta; `scanner-orchestration`, `vulnerability-triage`, `local-auth`, and `image-management` keep their current contracts. `local-auth` gains the role claim, which is additive.

## Approach

1. **Reuse `users.role` from `user-accounts-and-sso`, plus `@AdminOnly` gate.** `user-accounts-and-sso` owns `V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql` (`users.role` `ADMIN`|`MEMBER`, backfilled `ADMIN` for existing rows and bootstrap `ADMIN`). This change coordinates its `app_settings` migration onto PostgreSQL `V9__app_settings.sql` / SQLite `V4__app_settings.sql`, resolves `role` from the database in `SessionFilter`, and enforces admin settings writes with a `@NameBinding` filter (`@AdminOnly` + `AdminOnlyFilter`) instead of `@RolesAllowed` because this application authenticates with a hand-rolled JAX-RS `SecurityContext`.
2. **Settings are server state, not browser state.** A single `app_settings(key, value, updated_at, updated_by)` table with a closed key registry (`SettingKey`) and typed accessors in `SettingsService`. Defaults are code, not rows. `GET /api/settings` composes a read model (`general`, `ai` with `apiKeyConfigured`, `capabilities`) so the SPA never needs a second call to decide what to render.
3. **Availability is derived, never duplicated.** `capabilities.aiChat` is `mode != none`. The sidebar, the router guard, and the chat view all read that one flag from `useSettingsStore`; the proxy independently returns `409` when the provider is off, so the UI is a convenience and the backend is the authority.
4. **Keep the agent loop, move the transport.** `createOpenAICompatible` is pointed at `/api/ai` with a placeholder key; `AiProxyResource` forwards the request to the administrator-configured upstream with the real key, **forces** the configured `model`, forces `stream: true`, and pipes the SSE response back. The browser keeps `streamText`, the tool definitions, and the store integration; it never sees the secret and cannot switch models.
5. **Explanations are server-authored.** `POST /api/findings/{id}/explain` loads the finding (plus scan job and image reference), builds a fixed system prompt, and streams the model's deltas as `text/plain`. The client cannot supply prompt text, so the endpoint cannot be used as a generic LLM proxy.
6. **Settings UI is one route, four sections.** `/settings` is visible to everyone (read-only for `MEMBER`), with admin forms rendered disabled plus an explanatory alert. Appearance reuses `ThemeToggle`/`LocaleSelector` so no new client state is introduced.

## Locked assumptions

- One AI provider per deployment; `mode = openai-compatible` uses the OpenAI Chat Completions wire format (OpenAI, Azure-compatible gateways, Ollama `/v1`, LM Studio, vLLM).
- `builtin` mode is a first-class provider choice, not dead code: it keeps the zero-cost deterministic assistant reachable and satisfies "AI Chat appears when a provider is configured" without requiring a paid endpoint.
- The API key is stored in the database in plaintext but never serialized to any HTTP response, log line, or error message. Database access already grants full control of the deployment; encryption at rest is a follow-up.
- Existing `users` rows are backfilled as `ADMIN` because they were created by operators who already had full access. `UserService.createUser` defaults new rows to `MEMBER`.
- With `user-accounts-and-sso` retaining `V8`/`V3` (`users.role`, user management, and OIDC SSO), `MEMBER` accounts are exercised both through `UserService` / OIDC provisioning and direct test fixtures.
- The frontend keeps the Vercel AI SDK agent loop; only the model call is proxied. Tools continue to call the Tidecheck REST API with the session cookie.
- Explanations are advisory text: they never mutate triage state, never auto-close findings, and are labelled as AI-generated in the UI.
- Streaming is plain chunked `text/plain` for explanations and SSE passthrough for chat; no WebSocket or SSE library is introduced.

## Affected Areas

| Area | Impact | Description |
|---|---|---|
| `backend/src/main/resources/db/migration/postgresql/V9__app_settings.sql` | New | `app_settings` table (reuses `users.role` from `V8__user_accounts_and_sso.sql`) |
| `backend/src/main/resources/db/migration/sqlite/V4__app_settings.sql` | New | Same schema for the `sqlite`/dev profile (reuses `users.role` from `V3__user_accounts_and_sso.sql`) |
| `backend/src/main/java/io/tidecheck/domain/User.java`, `domain/AppSetting.java` | Modified/New | `Role` enum, `role` column; settings entity |
| `backend/src/main/java/io/tidecheck/security/` | Modified/New | `UserService` (role, bootstrap), `SessionFilter` (role resolution), `AuthResource` (`role` in `/me` and login), `AdminOnly`, `AdminOnlyFilter` |
| `backend/src/main/java/io/tidecheck/settings/` | New | `SettingKey`, `SettingsService`, `AiProviderMode`, settings records |
| `backend/src/main/java/io/tidecheck/api/SettingsResource.java` | New | Read model, general/AI updates, connection test |
| `backend/src/main/java/io/tidecheck/ai/` | New | `UpstreamAiClient` (JDK `HttpClient`, SSE passthrough), `AiProxyResource`, `FindingExplanationService` |
| `backend/src/main/java/io/tidecheck/api/FindingResource.java` | Modified | `POST /{id}/explain` |
| `backend/src/test/java/io/tidecheck/` | Modified/New | Role gate, settings masking/validation, proxy pinning/409/502, explanation streaming |
| `frontend/src/api/types.ts`, `stores/settings.ts`, `stores/auth.ts` | Modified/New | Settings read model, settings store, `role`/`isAdmin` |
| `frontend/src/router/{index.ts,guard.ts}`, `layouts/AppShell.vue` | Modified | `/settings` route, `requiresAi` meta, settings load, AI redirect |
| `frontend/src/components/layout/SidebarContent.vue` | Modified | Computed navigation, hide AI Chat, add Settings |
| `frontend/src/views/SettingsView.vue`, `components/settings/*` | New | General, AI Provider, Appearance, About |
| `frontend/src/lib/ai/{types.ts,agentTransport.ts}`, `stores/aiChat.ts` | Modified | Proxy transport, server-pinned model, remove browser config |
| `frontend/src/views/AiChatView.vue`, `components/ai-elements/*` | Modified/Deleted | Drop endpoint dialog + model selector; badge from settings |
| `frontend/src/components/vulnerabilities/*`, `stores/findings.ts` | Modified/New | Explain action, streaming panel, session cache |
| `frontend/src/views/{VulnerabilitiesView,ImageDetailView}.vue` | Modified | Wire the explain affordance |
| `frontend/src/i18n/{schema.ts,locales/en.ts,locales/es.ts}` | Modified | `settings.*`, `nav.settings`, `aiChat.*`, `findings.explain*` |
| `frontend/tests/`, `frontend/tests/e2e/workflows.spec.ts` | Modified/New | Settings store/view, nav gating, explain streaming, e2e |
| `docs/configuration.md`, `README.md` | Modified | Admin role, settings keys, AI provider setup |
| `openspec/config.yaml` | Modified | Refresh the stale context/testing blocks (it still claims no source code and no test runner exist) |

## Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| Migration collision with `user-accounts-and-sso` (both drafts originally planned `V8`/`V3`) | Resolved | `user-accounts-and-sso` retains PostgreSQL `V8__user_accounts_and_sso.sql` and SQLite `V3__user_accounts_and_sso.sql` (which define `users.role` with `ADMIN` backfill); `ai-provider-settings` coordinates on PostgreSQL `V9__app_settings.sql` and SQLite `V4__app_settings.sql` and reuses `users.role` |
| Provider API key leaks through logs, error bodies, or the settings read model | Med | Key lives only in `SettingsService`; `GET /api/settings` returns `apiKeyConfigured`; proxy and explanation errors are sanitized (`ApiExceptionMapper` never echoes request bodies); tests assert the key never appears in responses |
| Proxy becomes an open SSRF/LLM relay | Med | Upstream URL comes only from admin settings; the body's `model` is overwritten; only `POST /chat/completions` is forwarded; anonymous requests are rejected by `SessionFilter` |
| Streaming breaks behind a reverse proxy or in the native build | Med | Plain SSE passthrough with explicit `Cache-Control: no-cache` and `X-Accel-Buffering: no`; integration test with a JDK `HttpServer` upstream; manual smoke through `docker compose` |
| Explanations hallucinate CVE facts and mislead triage | Med | Fixed prompt restricts the model to the supplied scanner fields, forbids inventing CVSS/exploit data, and the UI labels the text as AI-generated and advisory |
| AI cost is unbounded | Med | Explanations are user-triggered, streamed once, and cached per session; chat is admin-configured; token usage is already surfaced by `AiContext`; budgets are explicitly out of scope |
| Admin gate is bypassable because `@RolesAllowed` does not see the hand-rolled `SecurityContext` | High if naive | Use `@AdminOnly` + `AdminOnlyFilter` reading the role resolved by `SessionFilter`; integration tests assert `403` for `MEMBER` on every write |
| Role lookup adds a query per API request | Low | Single indexed lookup on `users.username`, same trade-off already accepted by the SSO plan; measured in the integration suite |
| Settings load delays first paint or flickers the sidebar | Low | `authGuard` awaits `settings.ensureLoaded()` for authenticated routes; the sidebar treats "not loaded" as "hide AI Chat" (fail closed) |
| Non-admin sees a disabled form and thinks the app is broken | Low | Explicit `settings.adminOnlyHint` alert and disabled fields with `aria-describedby`; no hidden-but-editable controls |
| Removing the endpoint dialog breaks existing unit tests | High (expected) | Rewrite `frontend/tests/unit/ai-chat.spec.ts` around the settings store and the proxy transport; the dialog test moves to `settings.spec.ts` |

## Rollback Plan

- Code: revert the change. The AI Chat view returns to the browser-configured dialog (kept in git history), the sidebar entry is unconditional again, and the explain action disappears.
- Schema: `V9`/`V4` are additive (`app_settings` table only; `users.role` remains owned by `V8`/`V3`). Reverting code leaves `app_settings` unused and harmless; no data migration back is required.
- Settings: clearing `app_settings` restores code defaults (`mode = none`, scanners `trivy`+`grype`), which hides AI Chat but does not affect scanning.
- Proxy: removing `AiProxyResource` has no effect on any other endpoint; no other caller depends on it.
- Roles: reverting `SessionFilter` restores the previous permissive behaviour; the `role` column stays and is ignored.

## Dependencies

- Existing PostgreSQL/SQLite schema (including `users.role` from `V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql`); two new migrations (PostgreSQL `V9__app_settings.sql`, SQLite `V4__app_settings.sql`).
- JDK `java.net.http.HttpClient` (no new backend dependency) for upstream calls and streaming.
- Existing frontend primitives: `ui/card`, `ui/field`, `ui/select`, `ui/switch`, `ui/alert`, `ui/sheet`, `vee-validate` + Zod, `useAsyncData`.
- Existing Vercel AI SDK packages (`ai`, `@ai-sdk/vue`, `@ai-sdk/openai-compatible`) — no new npm dependency.
- **Coordination**: `openspec/changes/user-accounts-and-sso/` retains PostgreSQL `V8__user_accounts_and_sso.sql` and SQLite `V3__user_accounts_and_sso.sql` (defining `users.role` with `ADMIN` and `MEMBER` and backfilling existing rows to `ADMIN`). This change coordinates onto PostgreSQL `V9__app_settings.sql` and SQLite `V4__app_settings.sql` and reuses `users.role`.

## Success Criteria

- [x] An `ADMIN` can configure the AI provider at `/settings`; a `MEMBER` sees the same page read-only and receives `403` from every settings write.
- [x] The provider API key is never present in any HTTP response, log line, or frontend bundle; `GET /api/settings` reports only `apiKeyConfigured`.
- [x] With `mode = none`, AI Chat is absent from the sidebar and `/ai-chat` redirects to the dashboard; `POST /api/ai/chat/completions` returns `409`.
- [x] With `mode = builtin` or `openai-compatible`, AI Chat is visible, streams through the backend proxy, and the model selector is gone (the administrator pins the model).
- [x] Every finding row and the finding detail sheet expose "Explain"; the explanation streams, can be stopped, regenerated, and is labelled AI-generated.
- [x] Settings survive a restart and apply to new manual scans (default scanners) without a redeploy.
- [x] `mvn -B verify`, `mvn -B test -Dtest=ApiIntegrationTest,OidcFlowIntegrationTest -Dquarkus.test.profile=sqlite`, `npm run typecheck`, `npm run test:unit`, and `npm run test:e2e` pass (PostgreSQL `-Pintegration` Dev Services deferred until Docker daemon is running).
- [x] `docs/configuration.md` documents the role model and every settings key.
