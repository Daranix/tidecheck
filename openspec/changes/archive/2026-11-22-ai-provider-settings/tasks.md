# Tasks: Administrator-managed AI provider, settings area, and per-finding AI explanations

## Review Workload Forecast

| Field | Value |
|---|---|
| Estimated changed lines | 2,200–2,900 (≈1,300 production, ≈1,000 tests, ≈200 docs/i18n) |
| 400-line budget risk | High |
| 800-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR1 roles + settings backend; PR2 AI proxy + explanation backend; PR3 settings UI + nav gating + chat rewire; PR4 explain UI + i18n + e2e |
| Delivery strategy | auto-chain |
| Chain strategy | stacked-to-main |

Decision needed before apply: Resolved — reuse `users.role` from `user-accounts-and-sso` (`V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql`) and coordinate `app_settings` on `V9__app_settings.sql` / `V4__app_settings.sql`.
Chained PRs recommended: Yes
Chain strategy: stacked-to-main
400-line budget risk: High
800-line budget risk: High

Project budget is 800 lines (`openspec/config.yaml`); this change is split by layer so each PR stays reviewable on its own. Backend lands first because the frontend types depend on the response shapes.

### Suggested Work Units

| Unit | Scope | Base | Verify |
|---|---|---|---|
| 1 | Roles + settings persistence + settings API | main | `mvn -B verify` + integration profile |
| 2 | AI proxy + explanation endpoint + upstream client | PR 1 | `mvn -B verify` (fake upstream) |
| 3 | Settings store/view, sidebar + route gating, chat rewire | PR 2 | typecheck + unit tests |
| 4 | Explain affordance, i18n, docs, e2e | PR 3 | unit + e2e + manual smoke |

## Phase 1: Role prerequisite

- [x] 1.1 `backend/src/main/resources/db/migration/postgresql/V9__app_settings.sql` (new): create the `app_settings` table (see 2.1), reusing `users.role` (`ADMIN` | `MEMBER`, backfilled `ADMIN`) from `V8__user_accounts_and_sso.sql` (removing any conflicting `V8__user_roles_and_settings.sql`).
  - Acceptance: `users.role` exists from `V8`, existing rows read back as `ADMIN`, and `V9` applies cleanly.
- [x] 1.2 `backend/src/main/resources/db/migration/sqlite/V4__app_settings.sql` (new): create the `app_settings` table for the `sqlite`/dev profile, reusing `users.role` from `V3__user_accounts_and_sso.sql` (removing any conflicting `V3__user_roles_and_settings.sql`).
  - Acceptance: `mvn quarkus:dev` / `sqlite` test profile starts against SQLite with `V3` and `V4` applied cleanly.
- [x] 1.3 `backend/src/main/java/io/tidecheck/domain/User.java`: add `public enum Role { ADMIN, MEMBER }`, `@Enumerated(EnumType.STRING) @Column(nullable = false) public Role role = Role.MEMBER;`.
  - Acceptance: defaults to `MEMBER` for new entities; existing rows load as `ADMIN`.
- [x] 1.4 `backend/src/main/java/io/tidecheck/security/UserService.java`: `createUser(username, password)` sets `MEMBER`; `ensureBootstrapUser` sets `ADMIN`; add `Optional<Role> roleOf(String username)`.
  - Acceptance: bootstrap admin is `ADMIN`; a second local account is `MEMBER`.
- [x] 1.5 `backend/src/main/java/io/tidecheck/security/SessionFilter.java`: after `verifySession`, resolve the role from `UserService`, set `context.setProperty("tidecheck.role", role)`, and make `isUserInRole(role)` return real membership.
  - Acceptance: one indexed lookup per request; anonymous requests unchanged (`401`).
- [x] 1.6 `backend/src/main/java/io/tidecheck/security/AdminOnly.java` + `AdminOnlyFilter.java` (new): `@NameBinding` annotation + `@Priority(Priorities.AUTHORIZATION)` filter that returns `403 {"error":"forbidden"}` when the caller is not `ADMIN`.
  - Acceptance: no dependency on Quarkus `SecurityIdentity`; filter runs after `SessionFilter`.
- [x] 1.7 `backend/src/main/java/io/tidecheck/security/AuthResource.java`: include `role` in `/me` and login responses (map instead of `Map.of` where needed).
  - Acceptance: `{"username":"admin","role":"ADMIN"}`; login body unchanged otherwise.

## Phase 2: Settings backend

- [x] 2.1 `app_settings` DDL in `V9__app_settings.sql` / `V4__app_settings.sql`: `setting_key VARCHAR(120) PRIMARY KEY`, `setting_value TEXT NOT NULL`, `updated_at TIMESTAMP NOT NULL`, `updated_by VARCHAR(120)`.
- [x] 2.2 `backend/src/main/java/io/tidecheck/domain/AppSetting.java` (new): Panache entity mapped to `app_settings`; no lifecycle hooks.
- [x] 2.3 `backend/src/main/java/io/tidecheck/settings/SettingKey.java` (new): closed enum with the wire key (`scan.defaultScanners`, `ai.provider.mode`, `ai.provider.endpoint`, `ai.provider.modelId`, `ai.provider.apiKey`, `ai.provider.reasoningEffort`, `ai.provider.requireConfirmation`) and its default supplier.
- [x] 2.4 `backend/src/main/java/io/tidecheck/settings/AiProviderMode.java` (new): `NONE`, `BUILTIN`, `OPENAI_COMPATIBLE` with wire values `none`, `builtin`, `openai-compatible`.
- [x] 2.5 `backend/src/main/java/io/tidecheck/settings/SettingsService.java` (new): `@ApplicationScoped`; `read()`, `general()`, `ai()`, `capabilities()`, `updateGeneral(GeneralSettings)`, `updateAi(AiProviderUpdate, String actor)`, `apiKey()`; validation for scanners, endpoint scheme, model, mode combinations; `@Transactional` writes stamping `updated_by`/`updated_at`.
  - Acceptance: unknown keys are never written; the key is never included in `read()`; `clearApiKey` deletes the row; omitting `apiKey` preserves it.
- [x] 2.6 `backend/src/main/java/io/tidecheck/api/SettingsResource.java` (new, `@Path("/api/settings")`): `GET /` (authenticated), `PUT /general` (`@AdminOnly`), `PUT /ai` (`@AdminOnly`), `POST /ai/test` (`@AdminOnly`, 5s probe of `{endpoint}/models`, always `200` with `{ok, latencyMs?, error?}`).
  - Acceptance: field-level `400`s use the existing mapper shape; no key material in any response.
- [x] 2.7 `backend/src/main/java/io/tidecheck/scan/ScanResource.java` (and `ScanJobService` validation): validate requested scanners against `SUPPORTED_SCANNERS`, so the default setting cannot introduce an invalid value.
  - Acceptance: `POST /api/scans` with an unsupported scanner is `400`; existing valid requests unchanged.

## Phase 3: AI transport backend

- [x] 3.1 `backend/src/main/java/io/tidecheck/ai/UpstreamAiClient.java` (new): JDK `HttpClient`; `streamChatCompletion(...)` returning an `InputStream`; connect timeout 10s, response timeout 120s; sanitized failure mapping; never logs headers or bodies.
  - Acceptance: works with `http://localhost` (Ollama) and `https://` providers; no new Maven dependency.
- [x] 3.2 `backend/src/main/java/io/tidecheck/ai/AiProxyResource.java` (new, `@Path("/api/ai/chat/completions")`): `@POST @Blocking`; `409` when `mode=none`; parse the body just enough to overwrite `model`, force `stream=true`, and drop client `Authorization`; cap the body at 1 MiB; forward `{endpoint}/chat/completions` with `Authorization: Bearer <stored key>`; return `StreamingOutput` with `text/event-stream`, `Cache-Control: no-cache`, `X-Accel-Buffering: no`.
  - Acceptance: SSE bytes pass through untouched; `502 {"error":"ai provider request failed"}` before the first byte on upstream failure; `builtin` mode returns `409` (no upstream).
- [x] 3.3 `backend/src/main/java/io/tidecheck/ai/FindingExplanationService.java` (new): load `Finding` → `ScanJob` → `Image`; build the fixed system/user prompt from design.md; stream assistant deltas parsed from the upstream SSE; emit plain text; no persistence.
  - Acceptance: null `detail` produces an explicit "detail unavailable" prompt line; no CVSS/exploit invention instruction is omitted.
- [x] 3.4 `backend/src/main/java/io/tidecheck/api/FindingResource.java`: add `POST /{id}/explain` returning `StreamingOutput` with `text/plain; charset=utf-8`; `404` unknown finding, `409` provider disabled; no request body parameter.
  - Acceptance: status and triage are untouched; the endpoint ignores any client body and never accepts prompt text.

## Phase 4: Frontend foundation

- [x] 4.1 `frontend/src/api/types.ts`: add `export type Role = 'ADMIN' | 'MEMBER'`, `AppSettingsView { general, ai, capabilities, updatedBy, updatedAt }`, `AiProviderSettingsView`, `AiProviderMode`.
- [x] 4.2 `frontend/src/stores/auth.ts`: store `role`, expose `isAdmin`; read `role` from `/auth/me` and login.
- [x] 4.3 `frontend/src/stores/settings.ts` (new): `useAsyncData` for `GET /settings` with `immediate: false`; `ensureLoaded()`, `refresh()`, `isAdmin` (from auth), `aiChatAvailable`, `updateGeneral`, `updateAi`, `testProvider`; errors surfaced as strings.
- [x] 4.4 `frontend/src/router/index.ts`: add `/settings` (`titleKey: 'nav.settings'`); add `requiresAi?: boolean` to `RouteMeta`; mark `/ai-chat` with `requiresAi: true`.
- [x] 4.5 `frontend/src/router/guard.ts`: after `auth.initialize()`, `await settings.ensureLoaded()` for authenticated routes; redirect to `dashboard` when `to.meta.requiresAi && !settings.aiChatAvailable`; keep the login redirect intact.
  - Acceptance: no redirect loop; `/ai-chat` deep link lands on `/` when disabled; settings load once per page load.
- [x] 4.6 `frontend/src/layouts/AppShell.vue`: trigger `settings.ensureLoaded()` so the mobile and desktop sidebars agree.
- [x] 4.7 `frontend/src/components/layout/SidebarContent.vue`: turn `navigation` into a computed list; hide `aiChat` when `!settings.aiChatAvailable`; add `settings` entry with `Settings2` icon; keep the existing active-link logic.

## Phase 5: Settings UI

- [x] 5.1 `frontend/src/views/SettingsView.vue` (new): page header + four sections (`General`, `AI Provider`, `Appearance`, `About`); loading skeleton and error alert; `settings.adminOnlyHint` alert when `!auth.isAdmin`.
- [x] 5.2 `frontend/src/components/settings/GeneralSettingsCard.vue` (new): scanner checkboxes from `SUPPORTED_SCANNERS` with vee-validate + Zod (`at least one`), disabled for members, save → `settings.updateGeneral`.
- [x] 5.3 `frontend/src/components/settings/AiProviderSettingsCard.vue` (new): mode `Select`, endpoint/model/key fields (key shows `apiKeyConfigured` state, `Clear key` action, never pre-fills), reasoning effort, confirmation switch, `Test connection` button with inline result; Zod validation mirroring the server (`http(s)`, required when `openai-compatible`); save → `settings.updateAi`; disabled for members.
- [x] 5.4 `frontend/src/components/settings/AppearanceSettingsCard.vue` (new): renders the existing `ThemeToggle` and `LocaleSelector`; no new state.
- [x] 5.5 About block inside `SettingsView.vue`: read-only app name, provider mode, model, `updatedBy`/`updatedAt`; no new endpoint.

## Phase 6: Chat rewire

- [x] 6.1 `frontend/src/lib/ai/types.ts`: replace `AiEndpointConfig` with `AiRuntimeConfig { mode, modelId, reasoningEffort, requireConfirmation }`; keep `BUILTIN_LOCAL_MODEL_ID`.
- [x] 6.2 `frontend/src/lib/ai/agentTransport.ts`: `openai-compatible` → `createOpenAICompatible({ baseURL: '/api/ai', apiKey: 'server-managed', includeUsage: true })`; `builtin` → existing local model; remove endpoint/key handling.
- [x] 6.3 `frontend/src/stores/aiChat.ts`: delete `CONFIG_STORAGE_KEY`, `loadStoredConfig`, `persistConfig`, `updateModelId`; derive `runtimeConfig` from `useSettingsStore`; keep messages, usage, approvals, checkpoints, and the tool deps unchanged.
- [x] 6.4 `frontend/src/views/AiChatView.vue`: remove the `Configure endpoint` button and the `AiEndpointConfigDialog`; badge shows the configured model/host from settings; add a defensive `v-if` that renders a "provider not configured" empty state instead of the composer when unavailable.
- [x] 6.5 `frontend/src/components/ai-elements/AiEndpointConfigDialog.vue` and `AiModelSelector.vue`: delete; `AiPromptInput.vue` drops the model selector and `update:model-id` event; `ai-elements/index.ts` exports updated.
- [x] 6.6 `frontend/tests/unit/ai-chat.spec.ts`: remove the endpoint-dialog and localStorage tests; add proxy URL assertion, model pinning display, and unavailable-state test.

## Phase 7: Finding explanations UI

- [x] 7.1 `frontend/src/stores/findings.ts`: add `explanations: Record<number, { text, status: 'idle'|'streaming'|'done'|'error', error }>`, `explain(id, { force })` using raw `fetch('/api/findings/{id}/explain', { method: 'POST', credentials: 'include' })` + `response.body.getReader()`, `stopExplanation(id)`, `resetExplanations()`; cache in memory only.
  - Acceptance: concurrent requests for different findings do not clobber each other; `force` bypasses the cache; abort keeps partial text.
- [x] 7.2 `frontend/src/components/vulnerabilities/FindingExplanationPanel.vue` (new): props `finding`, `canExplain`; renders `Explain` CTA, streamed text (whitespace-preserved), `Stop`/`Regenerate`, error alert, AI-generated advisory badge; `aria-live="polite"`.
- [x] 7.3 `frontend/src/components/vulnerabilities/FindingDetailSheet.vue`: render the panel above `Separator`; keep the scanner `detail` block untouched and clearly labelled as scanner output.
- [x] 7.4 `frontend/src/views/VulnerabilitiesView.vue`: add an `Explain` row action (icon button with accessible label) next to `openDetails`; hidden when `!settings.aiChatAvailable`; opens the detail sheet with the explanation started.
- [x] 7.5 `frontend/src/views/ImageDetailView.vue`: same action wiring for its findings table (reuses the shared detail sheet).

## Phase 8: i18n, docs, and ODD context

- [x] 8.1 `frontend/src/i18n/schema.ts` + `locales/en.ts` + `locales/es.ts`: `nav.settings`; `settings.title`, `description`, `general*`, `ai*` (mode labels, endpoint/model/key hints, `keyConfigured`, `clearKey`, `test*`, `adminOnlyHint`, `saved`), `appearance*`, `about*`; `aiChat.providerNotConfigured`, `aiChat.managedByAdmin`; `findings.explain*` (`explain`, `explaining`, `stop`, `regenerate`, `aiGenerated`, `explainFailed`).
  - Acceptance: both locales structurally identical (`i18n.spec.ts` green); `MessageKey` derives automatically.
- [x] 8.2 `docs/configuration.md`: document `ADMIN`/`MEMBER`, that settings live in `app_settings` (not env), the provider modes, and that the key is write-only.
- [x] 8.3 `README.md`: replace the "configure the endpoint from the chat" instructions with the settings flow; mention that AI Chat is hidden until a provider is configured.
- [x] 8.4 `openspec/config.yaml`: refresh `context` (source exists; Quarkus + Vue 3 stack detected) and `testing` (`mvn -B verify`, `npm run typecheck`, `npm run test:unit`, `npm run test:e2e`) so later changes stop planning against a blank repo.
- [x] 8.5 Note in `openspec/changes/user-accounts-and-sso/proposal.md` confirming that `V8__user_accounts_and_sso.sql` / `V3__user_accounts_and_sso.sql` (including `users.role`) are retained by `user-accounts-and-sso` and `ai-provider-settings` coordinates on `V9__app_settings.sql` / `V4__app_settings.sql` reusing `users.role`.

## Phase 9: Tests

- [x] 9.1 `backend/src/test/java/io/tidecheck/security/RoleGateTest.java` (new): bootstrap `ADMIN`; new user `MEMBER`; `/me` and login include `role`; `403` for member writes, `401` anonymous, `200` for admin.
- [x] 9.2 `backend/src/test/java/io/tidecheck/settings/SettingsServiceTest.java` (new): defaults with no rows; scanner validation; endpoint/model validation per mode; key preserved/cleared; read model never contains the key.
- [x] 9.3 `backend/src/test/java/io/tidecheck/ai/AiProxyTest.java` (new): JDK `HttpServer` fake upstream; asserts pinned model, forced stream, injected key, dropped client auth header, SSE passthrough, `409` when disabled, `502` on pre-stream failure.
- [x] 9.4 `backend/src/test/java/io/tidecheck/ai/FindingExplanationTest.java` (new): `404` unknown, `409` disabled, prompt contains finding fields and the "detail unavailable" line, status unchanged after streaming.
- [x] 9.5 `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java`: settings round-trip, masking, admin gate, migration smoke (role default).
- [x] 9.6 `frontend/tests/unit/settings.spec.ts` (new): store URLs/mutations, admin vs member, provider test result rendering, `aiChatAvailable`.
- [x] 9.7 `frontend/tests/unit/views.spec.ts`: sidebar hides AI Chat at `mode=none`; `/ai-chat` redirect; `/settings` renders read-only for members; explain row action visibility.
- [x] 9.8 `frontend/tests/unit/stores.spec.ts`: findings explanation stream (mock `ReadableStream`), cache, `force`, abort.
- [x] 9.9 `frontend/tests/e2e/workflows.spec.ts`: mock `/api/settings`, `/api/findings/*/explain`; configure provider, assert AI Chat appears, explain a finding, assert streamed text and AI label.

## Phase 10: Verification

- [x] 10.1 `cd backend && mvn -B verify` (137 unit tests passed, 0 failures)
- [ ] 10.2 `cd backend && mvn -B verify -Pintegration` (requires Docker; PostgreSQL Dev Services deferred locally because Docker daemon is offline — all 17 `@QuarkusTest` integration tests in `ApiIntegrationTest` + `OidcFlowIntegrationTest` passed under `-Dquarkus.test.profile=sqlite`)
- [x] 10.3 `cd frontend && npm run typecheck` (passed, exit 0)
- [x] 10.4 `cd frontend && npm run test:unit` (17 files / 96 tests passed)
- [x] 10.5 `cd frontend && npm run test:e2e` (13 Playwright E2E tests passed)
- [ ] 10.6 Manual smoke: fresh deployment shows no AI Chat; admin configures Ollama at `http://host.docker.internal:11434/v1`, chat streams, model cannot be changed from the browser; member account sees read-only settings and `403` from the API; explain a HIGH finding and confirm the scanner detail is unchanged. (Deferred: Docker daemon offline / no local Ollama container running; covered by `AiProxyTest`, `FindingExplanationTest`, `ApiIntegrationTest`, `settings.spec.ts`, `ai-chat.spec.ts`, and `workflows.spec.ts`.)

## Definition of Done

- [x] Every scenario in `specs/admin-roles/spec.md`, `specs/settings/spec.md`, `specs/ai-provider/spec.md`, and `specs/finding-explanation/spec.md` is covered by automated unit, integration, and E2E tests.
- [x] No API response, log line, or frontend bundle contains the provider key.
- [x] AI Chat is unreachable (menu, route, and API) when `mode=none`, and reachable without a reload once a provider is configured.
- [x] No new runtime dependency was added for `ai-provider-settings` (uses JDK `HttpClient` and existing `@ai-sdk/openai-compatible`; `quarkus-oidc` belongs to `user-accounts-and-sso`).
- [x] `docs/configuration.md` documents the role model and every settings key.
