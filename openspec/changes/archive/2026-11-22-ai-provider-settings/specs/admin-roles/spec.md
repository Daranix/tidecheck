# Delta for admin-roles

## ADDED Requirements

### Requirement: Role model

The system MUST persist exactly one role per account in `users.role`, restricted to `ADMIN` and `MEMBER`. Existing accounts MUST be backfilled as `ADMIN`. Accounts created after this change MUST default to `MEMBER` unless the caller explicitly creates an administrator. The bootstrap account seeded from `tidecheck.auth.bootstrap.*` MUST be `ADMIN`.

#### Scenario: Existing deployment upgraded
- GIVEN a database with operators created before this change
- WHEN the migration runs
- THEN every existing row has `role = 'ADMIN'`
- AND every operator keeps the access they had before the upgrade

#### Scenario: Bootstrap account
- GIVEN an empty `users` table and configured bootstrap credentials
- WHEN the application starts
- THEN the seeded account has `role = 'ADMIN'`

#### Scenario: Default for new accounts
- GIVEN `UserService.createUser(username, password)` is called without a role
- WHEN the account is persisted
- THEN its role is `MEMBER`

### Requirement: Role in the session payload

`GET /api/auth/me` and `POST /api/auth/login` MUST include the caller's `role` alongside `username`. The role MUST be resolved from the database on every authenticated request, so a role change takes effect on the next request without re-issuing the session token.

#### Scenario: Session payload
- GIVEN a signed-in administrator
- WHEN `GET /api/auth/me` is requested
- THEN the response is `200` with `{"username":"admin","role":"ADMIN"}`

#### Scenario: Role change is immediate
- GIVEN a session cookie issued while the account was `MEMBER`
- WHEN the row is updated to `ADMIN`
- THEN the next request is treated as an administrator
- AND no re-login is required

### Requirement: Admin-only gate

Requests to administrator-only endpoints MUST be rejected with `403 {"error":"forbidden"}` when the session role is `MEMBER`, and with `401 {"error":"unauthorized"}` when there is no session. The gate MUST be enforced by the server independently of the SPA.

#### Scenario: Member attempts a settings write
- GIVEN a signed-in `MEMBER`
- WHEN `PUT /api/settings/ai` is requested
- THEN the response is `403` with `{"error":"forbidden"}`
- AND no setting is modified

#### Scenario: Anonymous attempt
- GIVEN no session cookie
- WHEN `PUT /api/settings/general` is requested
- THEN the response is `401` with `{"error":"unauthorized"}`

#### Scenario: Administrator attempt
- GIVEN a signed-in `ADMIN`
- WHEN `PUT /api/settings/general` is requested with a valid body
- THEN the response is `200` and the new value is persisted

### Requirement: Role-aware UI

The SPA MUST expose the current role from the session and MUST render administrator-only controls as disabled with an explanatory message for `MEMBER`, never as editable-but-rejected inputs.

#### Scenario: Member opens settings
- GIVEN a signed-in `MEMBER`
- WHEN `/settings` is opened
- THEN every editable control is disabled
- AND an alert explains that only administrators can change these settings
