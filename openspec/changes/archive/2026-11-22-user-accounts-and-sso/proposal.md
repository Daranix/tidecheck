# Proposal: User management, self-service password change, and OIDC SSO

## Intent

- Today Tidecheck has exactly one kind of account: a database row in `users` with a PBKDF2 hash, seeded from `tidecheck.auth.bootstrap.*`. There is no user list, no way to add an operator, no way to change a password from the UI, and no way to delegate authentication to an identity provider.
- **Detected**:
  - `io.tidecheck.security.UserService` already persists accounts and exposes `upsertPassword`, but only `authenticate`, `ensureBootstrapUser` and the private `createUser` are used. No HTTP surface manages users.
  - `AuthService` issues a stateless HS256 JWT stored in the `tidecheck_session` cookie; `SessionFilter` validates it and sets a `SecurityContext` whose `isUserInRole()` always returns `false`. There is no role model and no revocation: a token stays valid until `exp`.
  - `users` is `(id, username, password_hash, created_at, updated_at)` with `password_hash NOT NULL`; migrations live in `db/migration/postgresql` (V1..V7) and `db/migration/sqlite` (V1..V2, used by the `sqlite` profile and by dev mode).
  - The SPA has a single public route (`/login`) plus the authenticated shell; `SidebarContent.vue` renders a fixed `navigation` array, and `stores/auth.ts` holds only `username`.
  - Documentation is out of sync with the code: `README.md` and `docs/configuration.md` document `TIDECHECK_ADMIN_PASSWORD_HASH`, while `application.properties` and `docker-compose.example.yml` use `TIDECHECK_ADMIN_PASSWORD`.
- **Requested**: manage users, let a signed-in user change their own password, and support SSO through OpenID Connect.

## Scope

### In Scope
- Local account management: list, create, update (role, status, email), delete, and admin password reset.
- Two roles, `ADMIN` and `MEMBER`, enforced on the user-management endpoints; every other existing endpoint keeps today's behaviour (any authenticated operator).
- Self-service password change with current-password verification, and revocation of every other session on password, role, or status change.
- SSO with a single OIDC provider (authorization code flow) that maps an external identity to a local account and then issues the **same** local session cookie — no second session model in the SPA.
- UI: a `Users` area (admin only), an `Account` area (everyone), and a "Continue with <provider>" action on the login screen when SSO is configured.
- Configuration surface (`TIDECHECK_OIDC_*`), docs, Compose example and Makefile secrets.
- Fix the `TIDECHECK_ADMIN_PASSWORD_HASH` vs `TIDECHECK_ADMIN_PASSWORD` documentation drift as part of the auth documentation rewrite.

### Out of Scope
- Full RBAC on the existing areas (images, repositories, scans). Only user management is role-gated in this change; the wider policy rollout is a separate change.
- Multiple OIDC providers/tenants, SAML, LDAP, SCIM provisioning or group-to-role mapping from IdP claims.
- Email delivery: no invitations, no "forgot password" self-service reset, no email verification mail. An admin sets a password directly.
- Forced password rotation, password history, MFA/WebAuthn in Tidecheck itself (MFA is delegated to the IdP when SSO is used).
- RP-initiated logout against the IdP (`end_session_endpoint`). Sign-out clears the local session only; the IdP session is intentionally left alone.
- Rate limiting / lockout for the login endpoint (unchanged today, tracked as a risk).
- Renaming an existing username, and separating fatal vs. warning errors in account updates.

## Capabilities

### New Capabilities
- `user-management`: account CRUD, roles, status, admin password reset, last-administrator and self-modification guards, and the admin-only `Users` UI.
- `oidc-sso`: single-provider OIDC configuration, login initiation, identity linking/provisioning, disabled-provider behaviour, and mapping to the local session.

### Modified Capabilities
- `local-auth`: login now rejects disabled accounts, sessions carry a revocation epoch checked per request, and a signed-in operator can change their own password. The existing "Local authentication" requirement is restated with these additions; nothing is removed.

## Approach

- Keep **one** session mechanism. The OIDC code flow is only used to prove an external identity; the callback mints the existing `tidecheck_session` cookie. `SessionFilter` remains the single gate for `/api`, and the SPA keeps talking cookies to one backend.
- Extend `users` instead of introducing a parallel account table: `role`, `status`, `email`, `session_epoch`, nullable `password_hash`, `last_login_at`. A separate `user_identities` table maps `(issuer, subject)` to a user, so one account can have a local password and an SSO identity, and future providers stay additive.
- Revocation is a monotonic `session_epoch` included in the JWT and compared against the row on every authenticated request; a password change, admin reset, role change, disable or delete bumps it. `SessionFilter` already runs on every request, so the check costs one indexed lookup and finally makes `isUserInRole` meaningful.
- `UserService` stays the domain boundary for accounts; a thin `UserResource` adds HTTP and authorization, mirroring how `ImageResource`/`ImageService` are split today.
- OIDC uses `quarkus-oidc` with `application-type=web-app`. Only the login start resource is `@Authenticated`; Quarkus handles state/nonce/code exchange, and the restored request mints the local cookie. `quarkus.oidc.tenant-enabled` is bound to `TIDECHECK_OIDC_ENABLED` so the extension is inert (and the button hidden) when no provider is configured.
- Identity resolution is explicit and ordered: known `(issuer, subject)` → optional verified-email link (off by default) → optional JIT provisioning as `MEMBER` → deny. Nothing is linked by username guesswork.

## Locked assumptions

- One OIDC provider per deployment; `issuer` is the configured `tidecheck.oidc.issuer-url`, and tokens from any other issuer are rejected by Quarkus before our code runs.
- A deployment either has OIDC disabled (today's behaviour, byte-for-byte for the login screen) or fully configured; there is no half-configured state — startup fails fast when `TIDECHECK_OIDC_ENABLED=true` and a required value is missing.
- `quarkus-oidc`'s own session cookie is transient: it is consumed at the callback, and the SPA never depends on it.
- Existing `users` rows were created by operators who had full access; the migration therefore backfills them as `ADMIN`, not `MEMBER`.
- Session revocation is checked against the database on every request in v1. A cache is an optimisation, not a correctness requirement, and is not part of this change.
- Usernames are immutable once created; `email` is optional and unique case-insensitively when present.
- Passwords are validated by policy only (length 12..128, not equal to the username, differs from the current one). No composition rules, following NIST SP 800-63B guidance.
- The `sqlite` profile is real (dev mode uses it), so every schema change ships as two migrations, not one.
- Deleting a user removes the row and its identities; disabling preserves everything and is the recommended action. There is no audit log to preserve yet.

## Affected Areas

| Area | Impact | Description |
|---|---|---|
| `backend/src/main/resources/db/migration/postgresql/V8__user_accounts_and_sso.sql` | New | Role/status/epoch/email/last-login, nullable hash, `user_identities` |
| `backend/src/main/resources/db/migration/sqlite/V3__user_accounts_and_sso.sql` | New | Same schema via table rebuild (SQLite cannot drop `NOT NULL`) |
| `backend/src/main/java/io/tidecheck/domain/User.java`, `domain/UserIdentity.java` | Modified/New | New fields, `Role`/`Status` enums, identity mapping entity |
| `backend/src/main/java/io/tidecheck/security/` | Modified/New | `UserService`, `UserResource`, `PasswordPolicy`, `SessionFilter`, `AuthResource`, `AuthService`, `AdminBootstrap`, `oidc/*` |
| `backend/pom.xml`, `backend/src/main/resources/application*.properties` | Modified | `quarkus-oidc`, `TIDECHECK_OIDC_*` keys |
| `backend/src/test/java/io/tidecheck/security/`, `api/ApiIntegrationTest.java` | Modified/New | Policy, roles, guards, epoch, OIDC mapping, disabled-provider behaviour |
| `frontend/src/views/{UsersView,AccountView,LoginView}.vue` | New/Modified | Admin list, self-service password, SSO entry point |
| `frontend/src/stores/{users.ts,auth.ts}`, `api/types.ts` | New/Modified | Users store, role/authSource on the session |
| `frontend/src/router/index.ts`, `layouts/AppShell.vue`, `components/layout/SidebarContent.vue` | Modified | `/users`, `/account`, admin-only navigation |
| `frontend/src/components/settings/` | New | User form sheet, reset-password dialog, change-password form |
| `frontend/src/i18n/{schema.ts,locales/en.ts,locales/es.ts}` | Modified | `users.*`, `account.*`, `auth.sso*`, `nav.users`, `nav.account` |
| `docs/configuration.md`, `docker-compose.example.yml`, `Makefile`, `README.md` | Modified | OIDC variables, corrected bootstrap-admin variable name |
| `frontend/tests/` | Modified | Store, views, guard, login SSO, e2e |

## Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| OIDC misconfiguration locks every operator out of a hardened deployment | Med | Tenant disabled by default; `TIDECHECK_OIDC_ENABLED=false` leaves local login untouched; startup fails fast on a half-configured provider; local `ADMIN` accounts are never deleted by provisioning |
| Session epoch check adds a query per API request | Med | Single indexed lookup on `users.username`; measured in the integration test; venue for a cache documented but deferred |
| Account takeover by email linking | Low | Link-by-email is **off** by default and requires `email_verified=true` plus a unique match with no existing identity |
| Existing operators silently lose access after the role migration | Low | Backfill is `ADMIN` for every pre-existing row; only JIT-provisioned accounts start as `MEMBER` |
| SQLite rebuild drops the unique constraint or foreign keys | Med | Recreate `users_username_key` and `user_identities` in the same migration; open a dev SQLite database and assert both indexes exist |
| Loop between `SessionFilter` and Quarkus OIDC on `/api/auth/oidc/*` | Med | `SessionFilter` skips `api/auth/oidc/`; one integration test asserts anonymous 401 when the tenant is disabled (no redirect) |
| `quarkus-oidc` pulls in build-time config that breaks native image builds | Med | OIDC config is runtime; native build verified in `make build-image`/CI before merge |
| Admin password reset locks the target out mid-session with no warning | Low | Reset bumps the epoch deliberately; UI states it in the confirmation dialog |
| Password change silently breaks other devices | Low | Documented in the form; the acting session is re-issued in the same response |

## Rollback Plan

- Schema: V8 is additive except for `password_hash DROP NOT NULL` and the SQLite rebuild. Rolling back means restoring the V7/V2 schema; no other table references `users` except the new `user_identities`, so a downgrade only loses SSO links, not scans or findings.
- OIDC: set `TIDECHECK_OIDC_ENABLED=false` and redeploy. The tenant is inert, the login screen hides the SSO action, and local login still works. No data rollback needed.
- Roles: reverting the code removes the `@RolesAllowed("ADMIN")` checks; the `role` column can stay unused without affecting any existing endpoint.
- Revocation: reverting `SessionFilter` restores the previous stateless behaviour; existing cookies keep working because the extra claims are ignored, and the `epoch` column stays.
- Frontend: revert the routes/views; `SidebarContent` and `stores/auth.ts` fall back to the previous shape, and the existing `auth-store`/`views` tests keep passing.

## Dependencies

- New backend extension: `quarkus-oidc` (single tenant, no `quarkus-keycloak-authorization`).
- Existing: Panache/Hibernate, Flyway, `ApiExceptionMapper`, `PageView`, `quarkus-hibernate-validator`.
- Existing frontend primitives: `ui/sheet`, `ui/dialog`, `ui/table`, `ui/badge`, `ui/alert`, `vee-validate` + Zod, `useAsyncData`.
- No new frontend runtime dependency.
- **Coordination**: This change retains PostgreSQL `V8__user_accounts_and_sso.sql` and SQLite `V3__user_accounts_and_sso.sql` (which define `users.role` with `ADMIN`/`MEMBER` and backfill pre-existing operators to `ADMIN`). `openspec/changes/ai-provider-settings/` coordinates on PostgreSQL `V9__app_settings.sql` and SQLite `V4__app_settings.sql` and reuses `users.role`.

## Success Criteria

- [x] An `ADMIN` can list, create, edit, disable, delete and reset the password of local accounts from `/users`; a `MEMBER` gets `403` from the API and cannot see the route or the sidebar entry.
- [x] The last remaining administrator cannot be demoted, disabled or deleted, and nobody can change their own role, status or delete themselves.
- [x] Any signed-in local account can change its own password from `/account`; wrong current password is `401`, a weak password is `400` with a typed reason, and all other sessions stop working on the next request.
- [x] The acting session survives its own password change (the response carries a fresh cookie).
- [x] With `TIDECHECK_OIDC_ENABLED=false`, `GET /api/auth/config` reports SSO off, no OIDC redirect can be triggered, and the login screen is unchanged.
- [x] With a provider configured, an operator signs in through the IdP, the backend maps the identity to a local account, and the SPA receives the normal `tidecheck_session` cookie; the admin-only pages then respect that account's role.
- [x] A disabled account and a denied (non-provisioned) identity both land on `/login` with a distinct, translated reason.
- [x] `mvn -B verify`, `mvn -B test -Dtest=ApiIntegrationTest,OidcFlowIntegrationTest -Dquarkus.test.profile=sqlite`, `npm run typecheck`, `npm run test:unit` and `npm run test:e2e` pass with OIDC both disabled and enabled (the enabled suite uses `OidcWiremockTestResource`; PostgreSQL `-Pintegration` Dev Services deferred until Docker daemon is running).
- [x] `docs/configuration.md` documents `TIDECHECK_ADMIN_PASSWORD` (matching the code) and the full `TIDECHECK_OIDC_*` surface.
