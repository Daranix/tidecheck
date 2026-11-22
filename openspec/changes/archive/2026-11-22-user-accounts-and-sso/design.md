# Design: User management, self-service password change, and OIDC SSO

## Technical Approach

Four layers, landed in this order: schema, session model, account API, then the provider adapter.

1. **Schema** adds identity data to `users` (`role`, `status`, `email`, `session_epoch`, `last_login_at`, nullable `password_hash`) plus a `user_identities` table keyed by `(issuer, subject)`. PostgreSQL gets a plain `ALTER`; SQLite gets a table rebuild because it cannot drop `NOT NULL` in place.
2. **Sessions stay a signed cookie.** `AuthService` adds three claims — `ep` (revocation epoch), `src` (`LOCAL`/`OIDC`) and keeps `sub`. `SessionFilter` resolves the subject to the row, compares `ep`, rejects `DISABLED`, and builds a `SecurityContext` that finally answers `isUserInRole`. Role comes from the row, never from the token, so a stale token cannot carry a stale privilege.
3. **Accounts** are owned by `UserService` (domain rules) behind `UserResource` (HTTP + `@RolesAllowed("ADMIN")`), mirroring the `ImageService`/`ImageResource` split. Password policy lives in a small, testable `PasswordPolicy` class.
4. **SSO is an authentication adapter, not a second session system.** `quarkus-oidc` runs the code flow; the only endpoint it protects is `GET /api/auth/oidc/login`, which after a successful exchange mints the ordinary local cookie and redirects into the SPA.

## Architecture Decisions

| Option | Tradeoff | Decision | Rationale |
|---|---|---|---|
| Extend `users` (vs. a new `accounts` table) | Touches the only existing table | Yes | One entity, one login path, one `auth/me` shape. A second table would force a join on every authenticated request. |
| `session_epoch` claim + row check (vs. accepting TTL staleness) | One indexed lookup per API request | Yes | A password change or an admin disable must take effect immediately; 12h of stale access after an incident is not acceptable. `SessionFilter` already runs on every request, so the cost is one `users_username_key` lookup. |
| Role from the database (vs. role claim in the JWT) | Requires the row read we already do | Yes | Demotion cannot be defeated by a token issued an hour earlier. |
| Two roles `ADMIN`/`MEMBER` (vs. a permission model) | Coarse | Yes | The only privileged surface introduced here is user management. A permission table without a second consumer is speculative. |
| `@RolesAllowed` + `SessionFilter` roles (vs. hand-rolled checks in `UserResource`) | Relies on the JAX-RS security context | Yes | Standard annotation, checked before the resource method, impossible to forget in one method. |
| Hard delete + disable | Two verbs to explain | Both, guarded | Operations teams expect delete; disabling is the safe default and is what the UI recommends. Cascade removes identities only. |
| Admin reset with a supplied password (vs. generated one-time secret) | No email delivery exists | Supplied password | There is no channel to deliver a secret; the UI offers a generated password the admin can copy once. |
| SSO issues the local cookie (vs. adopting the IdP token as the session) | One extra exchange step | Yes | The SPA and `SessionFilter` already understand one cookie. It also keeps authorization local — an IdP claim change cannot silently widen access. |
| Quarkus `web-app` code flow (vs. hand-rolled OIDC client) | Less control over the redirect | Yes | `quarkus-oidc` handles discovery, state, nonce, PKCE and issuer/audience validation. Re-implementing that is a security liability. |
| Identity resolution: link by `(issuer, subject)` only, email linking opt-in | Extra admin step when an account exists | Yes | Email is only trustworthy with `email_verified=true`; linking by email silently would allow takeover when a provider lets users set an unverified address. |
| JIT provisioning on by default, `MEMBER` | An unknown IdP user gets an account | Yes | The deployment already trusts the IdP to authenticate; requiring a pre-created row would make SSO useless without a second admin workflow. It can be turned off to keep SSO closed. |
| RP-initiated logout | Requires persisting the `id_token` | No | Storing provider tokens only to shorten a logout is a worse trade than leaving the IdP session intact. Local sign-out is the contract; documented as a non-goal. |
| No rate limiting in this change | Login stays brute-forceable | Deferred | Out of proportion for a self-hosted single-tenant tool; belongs with the reverse-proxy guide, tracked as a risk. |

## Data Flow

```
Local login
  LoginView -> POST /api/auth/login -> UserService.authenticate (status ACTIVE, hash present)
             -> lastLoginAt = now()
             -> AuthService.issueToken(sub, src=LOCAL, ep) -> Set-Cookie tidecheck_session

SSO login
  LoginView <a href="/api/auth/oidc/login">
        |
        v
  GET /api/auth/oidc/login  @Authenticated  (SessionFilter skips api/auth/{login,config,oidc/*})
        |  anonymous -> quarkus-oidc challenge -> 302 IdP authorize (state/nonce/PKCE)
        |  IdP -> GET /api/auth/oidc/callback (handled by quarkus-oidc, no resource)
        |  quarkus-oidc exchanges code, validates ID token, restores the original request
        v
  GET /api/auth/oidc/login  (authenticated identity)
        OidcAccountService.resolve(issuer, subject, claims) -> User
        | known identity            -> user
        | unique verified email     -> link + user        (flag, default off)
        | else if jit enabled       -> create MEMBER user + identity
        | else                      -> 302 /login?error=not_provisioned
        v
  lastLoginAt = now(); AuthService.issueToken(sub, src=OIDC, ep) -> 302 / + Set-Cookie

Every /api request
  SessionFilter -> AuthService.verifyToken (signature, exp, src, ep)
                -> UserService.forSession(username, ep)   (row must exist, ACTIVE, ep equal)
                -> SecurityContext(username, roles, scheme=src)  -> @RolesAllowed("ADMIN")

Password change (self)
  POST /api/auth/password { currentPassword, newPassword }
    -> PasswordPolicy.validate(new, username)
    -> PasswordHasher.matches(current, hash)
    -> rotate hash + ep++ -> issue fresh cookie for the caller -> 200

Admin actions
  PATCH  /api/users/{id}          { email?, role?, status? }  -> guards -> ep++
  POST   /api/users/{id}/password { password }                -> guards -> ep++
  DELETE /api/users/{id}                                      -> guards -> row + identities gone
```

## File Changes

| File | Action | Purpose |
|---|---|---|
| `backend/src/main/resources/db/migration/postgresql/V8__user_accounts_and_sso.sql` | Create | `users` columns, `password_hash` nullable, `user_identities`, indexes; backfill `role = 'ADMIN'` |
| `backend/src/main/resources/db/migration/sqlite/V3__user_accounts_and_sso.sql` | Create | Same schema through a table rebuild; recreate `users_username_key` and `user_identities` |
| `backend/src/main/java/io/tidecheck/domain/User.java` | Modify | `Role`, `Status` enums; `email`, `role`, `status`, `sessionEpoch`, `lastLoginAt`; `rotatePassword` and `touchSecurity` bump the epoch |
| `backend/src/main/java/io/tidecheck/domain/UserIdentity.java` | Create | `userId`, `issuer`, `subject`, `email`, `displayName`, `createdAt`, `lastLoginAt` |
| `backend/src/main/java/io/tidecheck/security/PasswordPolicy.java` | Create | `validate(char[] password, String username, String currentHash)` returning a typed reason |
| `backend/src/main/java/io/tidecheck/security/UserService.java` | Modify | `list`/`page`, `create`, `update`, `delete`, `resetPassword`, `changeOwnPassword`, `forSession`, guards |
| `backend/src/main/java/io/tidecheck/security/UserResource.java` | Create | `GET/POST /api/users`, `PATCH/DELETE /api/users/{id}`, `POST /api/users/{id}/password` |
| `backend/src/main/java/io/tidecheck/security/AuthService.java` | Modify | `ep`/`src` claims; `Session(username, source, epoch, expiresAt)` |
| `backend/src/main/java/io/tidecheck/security/SessionFilter.java` | Modify | Skip `api/auth/oidc/`, resolve row, epoch/status check, roles, scheme = source |
| `backend/src/main/java/io/tidecheck/security/AuthResource.java` | Modify | `GET /config` (public), richer `/me`, `POST /password`, `lastLoginAt` on login |
| `backend/src/main/java/io/tidecheck/security/AdminBootstrap.java` | Modify | Seed the bootstrap operator as `ADMIN`; never overwrite an existing row's role |
| `backend/src/main/java/io/tidecheck/security/oidc/OidcSettings.java` | Create | Typed access to `quarkus.oidc.*` + `tidecheck.oidc.*`, startup validation |
| `backend/src/main/java/io/tidecheck/security/oidc/OidcAccountService.java` | Create | Identity resolution (known → email link → JIT → deny), username derivation |
| `backend/src/main/java/io/tidecheck/security/oidc/OidcLoginResource.java` | Create | `GET /api/auth/oidc/login` (`@Authenticated`) → local cookie → redirect |
| `backend/pom.xml` | Modify | `quarkus-oidc`; `quarkus-test-oidc-server` in test scope |
| `backend/src/main/resources/application.properties` | Modify | `quarkus.oidc.*` + `tidecheck.oidc.*` defaults (disabled) |
| `frontend/src/api/types.ts` | Modify | `UserView`, `UserList`, `SessionView`, `AuthConfigView` |
| `frontend/src/stores/users.ts` | Create | Paged list, create/update/delete/reset, `useAsyncData` conventions |
| `frontend/src/stores/auth.ts` | Modify | `role`, `authSource`, `hasPassword`, `isAdmin`, `changePassword`, `loadConfig` |
| `frontend/src/views/UsersView.vue` | Create | Admin list with status/role badges and row actions |
| `frontend/src/views/AccountView.vue` | Create | Session summary + change-password form |
| `frontend/src/views/LoginView.vue` | Modify | SSO action when `ssoEnabled`; `?error=` reasons |
| `frontend/src/components/settings/UserFormSheet.vue` | Create | Create/edit (username on create only, email, role, status) |
| `frontend/src/components/settings/ResetPasswordDialog.vue` | Create | Admin reset with generated password + copy |
| `frontend/src/components/settings/ChangePasswordForm.vue` | Create | vee-validate + Zod, current/new/confirm |
| `frontend/src/router/index.ts` | Modify | `/users` (admin meta), `/account` |
| `frontend/src/router/guard.ts` | Modify | Redirect non-admins away from `meta.adminOnly` routes |
| `frontend/src/components/layout/SidebarContent.vue` | Modify | `Account` entry for all, `Users` for admins |
| `frontend/src/i18n/{schema.ts,locales/en.ts,locales/es.ts}` | Modify | `nav.account`, `nav.users`, `users.*`, `account.*`, `auth.sso*` |
| `docs/configuration.md`, `docker-compose.example.yml`, `Makefile`, `README.md` | Modify | OIDC variables and the corrected bootstrap variable name |
| `backend/src/test/java/io/tidecheck/security/*` | Create/Modify | Policy, resolution, epoch, guards, roles |
| `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java` | Modify | Users CRUD, 403s, revocation, OIDC disabled + enabled |
| `frontend/tests/unit/*` | Modify/Create | `users-store`, `auth-store`, `views`, `router-guard` |
| `frontend/tests/e2e/*` | Modify | Login SSO button, admin-only navigation, password change flow |

## Interfaces / Contracts

All endpoints except the two marked public require the session cookie. Errors are JSON `{ "error": "<message>" }`, consistent with the existing resources.

### `GET /api/auth/config` (public)

```json
{ "ssoEnabled": true, "providerName": "Company SSO" }
```

`providerName` comes from `tidecheck.oidc.provider-name`; `ssoEnabled` is true only when the tenant is enabled **and** the three required values are present.

### `GET /api/auth/me`

```json
{ "username": "ada", "role": "ADMIN", "authSource": "OIDC", "hasPassword": false, "email": "ada@acme.test" }
```

Additive: `username` keeps its current meaning, so `stores/auth.ts` and the router guard keep working during the rollout.

### `POST /api/auth/password`

Request `{ "currentPassword": "...", "newPassword": "..." }` (both `char[]` at the JSON layer, matching the existing `LoginRequest`).

- `200` + `{ "username": "..." }` and a **fresh** `tidecheck_session` cookie (the caller stays signed in, every other session dies).
- `400` `{"error":"password too short"}` | `{"error":"password must differ from username"}` | `{"error":"password must differ from the current password"}` | `{"error":"password too long"}`.
- `401` `{"error":"invalid credentials"}` when `currentPassword` is wrong or missing.
- `409` `{"error":"account has no local password"}` for an SSO-only account.

### `GET /api/users?page={n}&size={n}&q={text}` (ADMIN)

`200` with the existing `PageView<UserView>` shape (`items`, `totalItems`, `totalPages`, `page`, `size`); `page` is 1-based, `size` defaults to `100` and is clamped `1..500` by `PageView.normalizeSize`; `q` matches username or email, case-insensitive; ordered by `username` ascending.

```json
{ "items": [ {
    "id": 3, "username": "ada", "email": "ada@acme.test",
    "role": "ADMIN", "status": "ACTIVE", "hasPassword": true,
    "authSources": ["LOCAL", "OIDC"],
    "lastLoginAt": "2026-11-22T10:04:11Z",
    "createdAt": "2026-11-20T08:00:00Z", "updatedAt": "2026-11-22T09:59:00Z"
} ], "totalItems": 1, "totalPages": 1, "page": 1, "size": 100 }
```

`403` `{"error":"forbidden"}` for a `MEMBER`.

### `POST /api/users` (ADMIN)

`{ "username": "ada", "email": "ada@acme.test", "role": "MEMBER", "password": "..." }` → `201` + `UserView`; `409` `{"error":"username already exists"}` / `{"error":"email already in use"}`; `400` with the policy reason.

### `PATCH /api/users/{id}` (ADMIN)

`{ "email": "...", "role": "ADMIN", "status": "DISABLED" }`, every field optional; `200` + `UserView`. Username is immutable (`400` `{"error":"username is immutable"}` if sent).

- `404` `{"error":"user not found"}`
- `409` `{"error":"cannot modify your own account"}` for role/status changes on the caller
- `409` `{"error":"last administrator"}` when the change would leave zero `ACTIVE` `ADMIN` accounts

### `DELETE /api/users/{id}` (ADMIN)

`204`; `404`; `409` `{"error":"cannot delete your own account"}`; `409` `{"error":"last administrator"}`.

### `POST /api/users/{id}/password` (ADMIN)

`{ "password": "..." }` → `204`. `409` `{"error":"cannot reset your own password here"}` (use `/api/auth/password`). Bumps the target's epoch, so its sessions fail on the next request.

### `GET /api/auth/oidc/login`

- Tenant enabled, anonymous → `302` to the provider authorization endpoint with `state`, `nonce`, PKCE.
- Tenant enabled, authenticated → `302 /` with the local session cookie.
- Denied identity → `302 /login?error=not_provisioned` or `?error=account_disabled`.
- Tenant disabled → `401` and **no** redirect (the button is never rendered in that mode).

### Schema

```sql
-- postgresql V8 (sqlite V3 mirrors it)
alter table users add column email text;
alter table users add column role text not null default 'MEMBER'
    check (role in ('ADMIN', 'MEMBER'));
alter table users add column status text not null default 'ACTIVE'
    check (status in ('ACTIVE', 'DISABLED'));
alter table users add column session_epoch integer not null default 0;
alter table users add column last_login_at timestamptz;
alter table users alter column password_hash drop not null;
update users set role = 'ADMIN';                     -- pre-existing operators keep their access
create unique index users_email_key on users (lower(email)) where email is not null;

create table user_identities (
    id bigint generated always as identity primary key,
    user_id bigint not null references users (id) on delete cascade,
    issuer text not null,
    subject text not null,
    email text,
    display_name text,
    created_at timestamptz not null default now(),
    last_login_at timestamptz,
    constraint user_identities_issuer_subject_key unique (issuer, subject)
);
create index user_identities_user_id_idx on user_identities (user_id);
```

SQLite note: `password_hash` is `not null` in `sqlite/V1__schema.sql`, and SQLite has no `ALTER COLUMN`. V3 rebuilds `users` (create `users_new`, copy with `role='ADMIN'`, drop, rename), recreates `users_username_key` as a unique index, then creates `user_identities` **after** the rebuild so the foreign key points at the final table.

## Frontend Composition

- `stores/auth.ts` gains `role`, `authSource`, `hasPassword`, `isAdmin`, `config` (from `/auth/config`) and `changePassword()`. `initialize()` reads the richer `/auth/me`; every new field is optional-typed so the store degrades if an older backend answers.
- `router/index.ts` adds `/account` (`account.title`) and `/users` (`users.title`, `meta.adminOnly = true`). `guard.ts` checks `auth.isAdmin` after `initialize()` and redirects a `MEMBER` to `/` — the server-side `403` remains the real boundary.
- `SidebarContent.vue` gets a second, lower navigation group: `Account` for everyone, `Users` only when `isAdmin`. It reuses the existing `isItemActive`/`cn` pattern.
- `UsersView.vue` mirrors `ImagesView.vue`: `PageHeader`, `DataTableContainer`, `TableSkeleton`, `TablePagination`, a debounced search box bound to `q`, and a `UserFormSheet` opened from a "New user" button or a row. Row actions: edit, reset password, enable/disable, delete (destructive `AlertDialog`, matching `ConfirmDeleteDialog`).
- `AccountView.vue` shows username, role, auth source and last sign-in, plus `ChangePasswordForm`. For `hasPassword === false` it renders an informational alert instead of the form ("managed by your identity provider").
- `LoginView.vue` fetches `/auth/config` on mount (public endpoint), renders the SSO action only when enabled, and maps `route.query.error` to `auth.ssoFailed`, `auth.ssoNotProvisioned` or `auth.ssoAccountDisabled`. The action is a real anchor to `/api/auth/oidc/login`, so the browser follows the redirect chain and the SPA never touches provider tokens.
- Every user-visible string goes through `i18n`; `schema.ts` is the source of truth and `en`/`es` must stay structurally identical (the existing `i18n.spec.ts` enforces it).

## Test Strategy

- **Unit (`PasswordPolicyTest`)**: too short, too long, equals username (case-insensitive), equals current hash, and the accepted path.
- **Unit (`OidcAccountServiceTest`)**: known identity wins; email link requires `email_verified=true` and is ignored when the flag is off; JIT creates `MEMBER` with a sanitized unique username (`ada`, `ada-2`); no `password_hash` is set; disabled user is denied; unknown issuer claim is denied.
- **Unit (`AuthServiceTest`)**: `ep`/`src` round-trip; a token without `ep` is rejected; tampering still fails.
- **Integration (`ApiIntegrationTest`, `@Tag("integration")`)**: `MEMBER` gets `403` on every `/api/users` verb; `ADMIN` CRUD happy path; duplicate username/email `409`; last-admin and self-modification guards; admin reset invalidates the target's cookie while the admin keeps working; self password change keeps the caller's session and kills a second session; `/api/auth/me` shape; `POST /api/auth/login` rejects `DISABLED`; `/api/auth/config` is public and reports SSO off by default; `GET /api/auth/oidc/login` returns `401` (not `302`) with the tenant disabled.
- **Contract (test-scope `quarkus-test-oidc-server`)**: a dedicated profile drives `/api/auth/oidc/login` following redirects, asserts the `tidecheck_session` cookie is set, `/api/auth/me` reports `authSource: "OIDC"`, and a second login reuses the same account instead of provisioning a duplicate.
- **Frontend unit**: `users-store` (URLs, paging, mutations), `auth-store` (new fields, `isAdmin`, `changePassword`), `views` (`UsersView` renders rows and guards actions, `AccountView` hides the form without a password, `LoginView` shows the SSO action and the error mapping), `router-guard` (member redirected from `/users`).
- **E2E**: admin creates a user who cannot see `Users`; self password change keeps the operator signed in; SSO button appears only when the mocked `/api/auth/config` enables it.
- **Manual**: real provider (or Keycloak in Compose) round trip; disable the provider and confirm local login still works; verify a `DISABLED` operator is rejected by both paths.

## Compatibility / Migration

- `POST /api/auth/login` keeps its payload and success shape; the change is that `DISABLED` accounts and accounts without a local password now fail with the same `401`.
- `GET /api/auth/me` only gains fields; `POST /api/auth/logout` is untouched.
- The JWT gains claims. Old tokens (no `ep`) are rejected by the new filter — a one-time re-login after deploy, acceptable for a self-hosted tool and called out in the release notes.
- `Users` created before V8 become `ADMIN`, so no operator loses access.
- `quarkus.oidc.tenant-enabled` defaults to `false`; a deployment that never sets `TIDECHECK_OIDC_*` behaves exactly as today.
- The OIDC tenant is inert when disabled: no discovery call at startup, no auth mechanism on the login path.
- Native image: `quarkus-oidc` is supported in native mode; the change must keep `make build-image` green (CI already builds both images).

## Non-Goals

- Enforcing roles on images, repositories, scans or triage.
- Provider group/claim mapping to Tidecheck roles.
- RP-initiated logout, token storage, refresh tokens, offline access.
- Password expiry, history reuse checks, forced first-login rotation, account lockout.
- Invitations, email verification, or self-service "forgot password".
- Auditing who changed which account beyond the existing server logs.
