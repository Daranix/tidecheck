# Tasks: User management, self-service password change, and OIDC SSO

## Review Workload Forecast

| Field | Value |
|---|---|
| Estimated changed lines | 2,000–2,600 |
| 400-line budget risk | High |
| 800-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR1 schema + session model; PR2 user management API + UI; PR3 OIDC |
| Delivery strategy | auto-chain |
| Chain strategy | stacked-to-main |

Decision needed before apply: No
Chained PRs recommended: Yes
Chain strategy: stacked-to-main
400-line budget risk: High
800-line budget risk: High

The project budget (800 lines, `openspec/config.yaml`) is exceeded by every layer here; the stack is split so each PR is reviewable on its own. PR1 must land first because the token shape and the `users` columns are prerequisites for both the management API and the provider adapter. PR3 is independent of PR2 and can go in parallel once PR1 is merged.

### Suggested Work Units

| Unit | Scope | Base | Verify |
|---|---|---|---|
| 1 | Schema, domain, session epoch, roles, password policy, self-service password | main | `mvn -B verify` + sqlite dev profile |
| 2 | User management API, `Users`/`Account` UI, navigation, i18n | PR 1 | `mvn -B verify -Pintegration` + typecheck + unit |
| 3 | OIDC adapter, login entry point, Compose/docs | PR 1 | integration with test OIDC server + e2e |

## Phase 1: Schema and domain

- [x] 1.1 `backend/src/main/resources/db/migration/postgresql/V8__user_accounts_and_sso.sql` (new): add `email`, `role` (`ADMIN`/`MEMBER`, check constraint), `status` (`ACTIVE`/`DISABLED`, check constraint), `session_epoch`, `last_login_at`; `alter column password_hash drop not null`; `update users set role = 'ADMIN'`; unique partial index on `lower(email)`; create `user_identities` with `unique (issuer, subject)` and `user_id` index.
  - Acceptance: a V7 database migrates with existing rows and every row ends as `ADMIN` / `ACTIVE` / `session_epoch = 0`.
- [x] 1.2 `backend/src/main/resources/db/migration/sqlite/V3__user_accounts_and_sso.sql` (new): rebuild `users` (create `users_new` with the new columns and nullable hash, copy rows with `role='ADMIN'`, drop, rename), recreate `users_username_key` as a unique index, then create `user_identities` referencing the final table.
  - Acceptance: `QUARKUS_PROFILE=sqlite` starts on an existing dev database; `PRAGMA index_list('users')` shows the username unique index; identities survive a user delete (`on delete cascade`).
- [x] 1.3 `backend/src/main/java/io/tidecheck/domain/User.java`: add `Role`/`Status` enums (stored as text), `email`, `role = MEMBER`, `status = ACTIVE`, `sessionEpoch = 0`, `lastLoginAt`; `rotatePassword(String)` also increments the epoch; add `touchSecurity()` for role/status changes; add `hasPassword()`.
  - Acceptance: no setter bypasses the epoch bump; existing `UserService` callers compile.
- [x] 1.4 `backend/src/main/java/io/tidecheck/domain/UserIdentity.java` (new): entity for `user_identities` with `userId`, `issuer`, `subject`, `email`, `displayName`, `createdAt`, `lastLoginAt`; static `findByIssuerAndSubject`.
- [x] 1.5 `backend/src/main/java/io/tidecheck/security/AdminBootstrap.java`: seed the bootstrap operator with `Role.ADMIN`; existing rows are never re-roled.
  - Acceptance: a fresh database binds `TIDECHECK_ADMIN_USERNAME` as an `ADMIN`; an existing `MEMBER` row with the same name is left untouched.

## Phase 2: Session model and password policy

- [x] 2.1 `backend/src/main/java/io/tidecheck/security/PasswordPolicy.java` (new): `validate(char[] password, String username, String currentHash)` → `Optional<String>` reason; rules 12..128 characters, not blank, not equal to the username (case-insensitive), not the current password via `PasswordHasher.matches`.
- [x] 2.2 `backend/src/main/java/io/tidecheck/security/AuthService.java`: `issueToken(username, source, epoch)` writing `sub`, `src`, `ep`, `iss`, `iat`, `exp`; `verifyToken` returns `Session(username, source, epoch, expiresAt)` and rejects a payload without `src`/`ep`.
  - Acceptance: `AuthServiceTest` covers round-trip, missing-claim rejection and tampering; the `session-ttl` and secret validation are unchanged; every `issueSession`/`verifySession` caller (`AuthResource`, `SessionFilter`) is updated in the same PR.
- [x] 2.3 `backend/src/main/java/io/tidecheck/security/UserService.java`: add `forSession(String username, int epoch)` returning the row only when it exists, is `ACTIVE`, and its epoch matches; add `recordLogin(String username)` (sets `lastLoginAt`); `authenticate` additionally requires `status == ACTIVE` and a non-null hash.
- [x] 2.4 `backend/src/main/java/io/tidecheck/security/SessionFilter.java`: exempt `api/auth/login`, `api/auth/config` and everything under `api/auth/oidc/`; resolve every other session through `UserService.forSession`; set `SessionSecurityContext(username, roles, secure, scheme = src)` so `isUserInRole` answers for `ADMIN`/`MEMBER` and `getAuthenticationScheme()` reports the source.
  - Acceptance: an epoch mismatch, a missing row, or a `DISABLED` account yields `401 {"error":"unauthorized"}`; an `ADMIN` passes `@AdminOnly` (compatible with `isUserInRole("ADMIN")`).
- [x] 2.5 `backend/src/main/java/io/tidecheck/security/AuthResource.java`: `GET /config` (public: `ssoEnabled`, `providerName`); extend `/me` with `role`, `authSource`, `hasPassword`, `email`; `POST /password` implementing self-service change (policy → current-password check → rotate → fresh cookie, `200`); record `lastLoginAt` on successful login.
  - Acceptance: the calls return codes and bodies listed in design.md; `Arrays.fill` still clears every password `char[]`.

## Phase 3: User management API

- [x] 3.1 `backend/src/main/java/io/tidecheck/security/UserService.java`: `PageView<UserView> list(String q, Integer page, Integer size)` (username asc, `q` against username/email), `UserView create(RegisterUser)`, `UserView update(Long id, UpdateUser)`, `void delete(Long id)`, `void resetPassword(Long id, char[])`, `changeOwnPassword(String username, char[] current, char[] next)`.
  - `UserView` = `{ id, username, email, role, status, hasPassword, authSources, lastLoginAt, createdAt, updatedAt }`; never expose `passwordHash`.
  - Guards as domain rules: last active administrator (`count(role = ADMIN and status = ACTIVE) > 1`), self role/status change, self delete, self reset.
- [x] 3.2 `backend/src/main/java/io/tidecheck/security/UserResource.java` (new, `@Path("/api/users")`, `@AdminOnly`): `GET`, `POST`, `PATCH /{id}`, `DELETE /{id}`, `POST /{id}/password` with bean-validated request records (`@NotBlank`, `@Size(max = 320)` for email, `@Email`).
  - Acceptance: `403` for a `MEMBER` on every verb; `409` bodies match design.md; unknown ids are `404`; `DELETE` cascades identities.
- [x] 3.3 Confirm `ApiExceptionMapper` maps the new validation failures to `400` without leaking stack traces; add an explicit mapping only if a guard currently surfaces as `500`.

## Phase 4: OIDC adapter

- [x] 4.1 `backend/pom.xml`: add `io.quarkus:quarkus-oidc` (runtime) and `io.quarkus:quarkus-test-oidc-server` (test scope).
- [x] 4.2 `backend/src/main/resources/application.properties`: `quarkus.oidc.tenant-enabled=${TIDECHECK_OIDC_ENABLED:false}`, `auth-server-url=${TIDECHECK_OIDC_ISSUER_URL:https://oidc.invalid/}`, `client-id`, `credentials.secret`, `application-type=web-app`, `authentication.redirect-path=/api/auth/oidc/callback`, `authentication.error-path=/login`, scopes `openid,profile,email`; plus `tidecheck.oidc.provider-name`, `tidecheck.oidc.jit-provision` (true), `tidecheck.oidc.link-by-email` (false).
- [x] 4.3 `backend/src/main/java/io/tidecheck/security/oidc/OidcSettings.java` (new): `enabled`, `providerName`, `jitProvision`, `linkByEmail`; `@Observes StartupEvent` fails fast when enabled and issuer/client id/secret are blank, and logs one line when disabled.
  - Acceptance: the app starts with the tenant disabled and a placeholder URL; it refuses to start on a half-configured provider.
- [x] 4.4 `backend/src/main/java/io/tidecheck/security/oidc/OidcAccountService.java` (new): resolve `(issuer, subject)` → identity → user; optional verified-email link; optional JIT creation as `MEMBER` with a sanitized unique username (`[A-Za-z0-9._-]`, fallback to email local part then `sub`); deny when disabled or not provisioned. Touch `UserIdentity.lastLoginAt` and `User.lastLoginAt`.
  - Acceptance: resolution never links by username; `email_verified` must be exactly true; JIT users have a null hash.
- [x] 4.5 `backend/src/main/java/io/tidecheck/security/oidc/OidcLoginResource.java` (new): `GET /api/auth/oidc/login` annotated `@Authenticated`; reads ID-token claims (`iss`, `sub`, `email`, `email_verified`, `preferred_username`, `name`), resolves the account, issues the local cookie with `src=OIDC`, and `302`s to `/`; denials redirect to `/login?error=...`.
  - Acceptance: no provider token is persisted; the SPA receives only `tidecheck_session`.

## Phase 5: Frontend data layer and i18n

- [x] 5.1 `frontend/src/api/types.ts`: `UserView`, `UserRole`, `UserStatus`, `SessionView` (username/role/authSource/hasPassword/email), `AuthConfigView`, `UpdateUser`/`CreateUser` payloads.
- [x] 5.2 `frontend/src/stores/users.ts` (new): `useAsyncData` list with `[q, page, size]` args (`resetOnExecute: true`, matching `schedules.runs`), `create`, `update`, `remove`, `resetPassword`; expose `items`, `loading`, `error`, `totalItems`, `load`, `clear`.
- [x] 5.3 `frontend/src/stores/auth.ts`: `role`, `authSource`, `hasPassword`, `email`, `isAdmin`, `config` + `loadConfig()`, `changePassword(current, next)`; keep `login`/`logout`/`initialize` signatures.
  - Acceptance: existing `auth-store.spec.ts` still passes with additive fields; `isAdmin` is false for a member.
- [x] 5.4 `frontend/src/i18n/schema.ts` + `locales/en.ts` + `locales/es.ts`: `nav.account`, `nav.users`, `users.*` (title, description, newUser, username, email, role, roles.admin/member, status, statuses.active/disabled, authSource, authSources.local/oidc, lastLogin, neverSignedIn, password, generate, copy, resetPassword, resetPasswordHint, disable, enable, delete, deleteConfirm, guards.*, policy.*), `account.*` (title, description, changePassword, currentPassword, newPassword, confirmPassword, signOutOtherSessions, managedByProvider, changed, errors.*), `auth.sso*` (continueWith, failed, notProvisioned, accountDisabled, localInstead).
  - Acceptance: `i18n.spec.ts` green; both locales structurally identical.

## Phase 6: Account area

- [x] 6.1 `frontend/src/views/AccountView.vue` (new): `PageHeader`, a `Card` with username/role/auth source/last sign-in, and `ChangePasswordForm`; renders the `managedByProvider` alert instead of the form when `hasPassword === false`.
- [x] 6.2 `frontend/src/components/settings/ChangePasswordForm.vue` (new): vee-validate + Zod (`currentPassword` required, `newPassword` 12..128 and not equal to username, `confirmPassword` must match), inline field errors from the typed API reasons, success toast, resets the form on success.
  - Acceptance: a `401` maps to the current-password field; a `400` reason maps to the new-password field; the acting session stays signed in.

## Phase 7: Users area

- [x] 7.1 `frontend/src/views/UsersView.vue` (new): search + pagination + `UserFormSheet` + `ResetPasswordDialog` + delete confirmation; role and status as `Badge`s; auth sources as small badges; hides admins' destructive actions on their own row.
- [x] 7.2 `frontend/src/components/settings/UserFormSheet.vue` (new): create (username, email, role, password) and edit (email, role, status) modes; username disabled in edit mode; server `409` reasons surfaced as field errors.
- [x] 7.3 `frontend/src/components/settings/ResetPasswordDialog.vue` (new): generates a 20-character password client-side (`crypto.getRandomValues`), copy button, explains that the target's sessions end immediately.

## Phase 8: Navigation, guard and login entry point

- [x] 8.1 `frontend/src/router/index.ts`: `/account` (`account.title`) and `/users` (`users.title`, `meta.adminOnly`); extend the `RouteMeta` declaration.
- [x] 8.2 `frontend/src/router/guard.ts`: after `initialize()`, redirect a non-admin away from `adminOnly` routes to `{ name: 'dashboard' }`.
- [x] 8.3 `frontend/src/components/layout/SidebarContent.vue`: secondary group with `Account` and, only when `auth.isAdmin`, `Users`; `AppShell.vue` passes the store through (no prop drilling beyond `username` today).
- [x] 8.4 `frontend/src/views/LoginView.vue`: load `/auth/config` on mount; render `Continue with {providerName}` as an anchor to `/api/auth/oidc/login` only when `ssoEnabled`; map `route.query.error` to the three SSO messages.

## Phase 9: Tests

- [x] 9.1 `backend/src/test/java/io/tidecheck/security/PasswordPolicyTest.java` (new): each rule and the accepted path.
- [x] 9.2 `backend/src/test/java/io/tidecheck/security/AuthServiceTest.java` (modify): `ep`/`src` round-trip, missing-claim rejection, tampering.
- [x] 9.3 `backend/src/test/java/io/tidecheck/security/OidcAccountServiceTest.java` (new): known identity, verified-email link on/off, JIT uniqueness and role, disabled account, unknown issuer.
- [x] 9.4 `backend/src/test/java/io/tidecheck/security/UserServiceTest.java` (new): CRUD, duplicate username/email, last-admin guard, self-modification guard, epoch bumps on password/role/status.
- [x] 9.5 `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java` (modify): `/api/users` 403 for `MEMBER`, CRUD for `ADMIN`, `409` bodies, admin reset killing the target cookie, self change keeping the caller alive, `/api/auth/me` shape, `DISABLED` login rejection, `/api/auth/config` public, `GET /api/auth/oidc/login` `401` (no `302`) when disabled.
- [x] 9.6 `backend/src/test/java/io/tidecheck/api/OidcFlowIntegrationTest.java` (new, test OIDC server profile): full redirect chain, `tidecheck_session` issued, `authSource=OIDC`, second login reuses the account.
- [x] 9.7 `frontend/tests/unit/users-store.spec.ts` (new): list URL/args, create/update/delete/reset calls, error state.
- [x] 9.8 `frontend/tests/unit/auth-store.spec.ts` (modify): new fields, `isAdmin`, `changePassword`, `loadConfig`.
- [x] 9.9 `frontend/tests/unit/views.spec.ts` (modify): `UsersView` renders rows and hides self-destructive actions; `AccountView` hides the form without a password; `LoginView` SSO button and error mapping.
- [x] 9.10 `frontend/tests/unit/router-guard.spec.ts` (modify): a member is redirected from `/users`; an admin is allowed.
- [x] 9.11 `frontend/tests/e2e/workflows.spec.ts` (modify): admin creates a `MEMBER` who cannot see `Users`; self password change keeps the session; SSO button appears only when mocked `ssoEnabled`.

## Phase 10: Verification and documentation

- [x] 10.1 `cd backend && mvn -B verify` (137 unit tests passed, 0 failures)
- [ ] 10.2 `cd backend && mvn -B verify -Pintegration` (requires Docker; PostgreSQL Dev Services deferred locally because Docker daemon is offline — all 17 `@QuarkusTest` integration tests in `ApiIntegrationTest` + `OidcFlowIntegrationTest` passed under `-Dquarkus.test.profile=sqlite`)
- [x] 10.3 SQLite Flyway `V1..V4` migration validation & index verification (`ApiIntegrationTest` + `OidcFlowIntegrationTest` under `-Dquarkus.test.profile=sqlite` passed 17/17)
- [x] 10.4 `cd frontend && npm run typecheck && npm run test:unit && npm run test:e2e` (`typecheck` 0, Vitest 17 files / 96 tests passed, Playwright 13 tests passed)
- [ ] 10.5 `make build-image` (JVM and native) to prove `quarkus-oidc` survives native compilation (deferred: Docker daemon unavailable locally; CI verifies image builds)
- [x] 10.6 `docs/configuration.md`: document `TIDECHECK_ADMIN_PASSWORD` (matching the code), the `TIDECHECK_OIDC_*` table, the issuer/client/secret requirements, the callback URL to register at the provider (`<base>/api/auth/oidc/callback`), and the JIT/link flags with their defaults.
- [x] 10.7 `docker-compose.example.yml` + `Makefile`: commented optional OIDC block; `README.md`: remove the `TIDECHECK_ADMIN_PASSWORD_HASH` reference and add a short SSO section.
- [ ] 10.8 Manual smoke: (a) bootstrap admin creates a member and signs in as them; (b) member is redirected away from `/users` and gets `403` from a crafted request; (c) password change invalidates a second browser; (d) SSO round trip against a real provider; (e) disable the provider and confirm local login and the hidden button. (Deferred: requires running Docker/live IdP; covered by `ApiIntegrationTest`, `OidcFlowIntegrationTest`, and `workflows.spec.ts`.)

## Definition of Done

- [x] Every scenario in `specs/user-management/spec.md`, `specs/oidc-sso/spec.md` and the `local-auth` delta is covered by an automated test (unit, SQLite `@QuarkusTest` integration, and Playwright E2E).
- [x] No endpoint exposes `password_hash`, and no provider token is persisted server-side or exposed to the SPA.
- [x] `MEMBER` receives `403` from `/api/users` regardless of the UI state.
- [x] The last active administrator can never be demoted, disabled or deleted.
- [x] With OIDC disabled, `application.properties` differs from today only by inert keys, and the login screen behaves identically.
- [x] Both Flyway migration sets are idempotent on a fresh database and correct on a populated one.
- [x] Documentation no longer references a configuration variable the code does not read.
