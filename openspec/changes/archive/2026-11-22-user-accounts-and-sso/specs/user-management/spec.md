# Delta for user-management

## ADDED Requirements

### Requirement: Account listing

The system MUST expose the local operator accounts at `GET /api/users` to authenticated sessions holding the `ADMIN` role, using the existing `PageView` envelope. The listing MUST support an optional case-insensitive text filter over username and email, MUST order results by username ascending, and MUST NOT expose password hashes.

Every entry MUST report the identifier, username, email, role, status, whether a local password exists, the authentication sources in use, and the last successful sign-in when known.

#### Scenario: Administrator lists accounts
- GIVEN two accounts, `admin` and `ada`
- WHEN an `ADMIN` requests `GET /api/users`
- THEN both accounts are returned ordered by username
- AND no response field contains the stored password hash

#### Scenario: Member is denied
- GIVEN a session whose role is `MEMBER`
- WHEN `GET /api/users` is requested
- THEN the response is `403` with `{"error":"forbidden"}`
- AND no account data is returned

#### Scenario: Filtering
- GIVEN accounts `ada` (`ada@acme.test`) and `bob`
- WHEN `GET /api/users?q=acme` is requested
- THEN only `ada` is returned

### Requirement: Account lifecycle

The system MUST allow an `ADMIN` to create, update and delete local accounts through `POST /api/users`, `PATCH /api/users/{id}` and `DELETE /api/users/{id}`.

- Creation MUST require a username, a password satisfying the password policy, and MUST accept an optional email and role; a missing role MUST default to `MEMBER`.
- Update MUST accept email, role and status only; the username MUST be immutable.
- Deletion MUST remove the account and its external identities.
- Duplicate usernames and duplicate emails MUST be rejected with `409`, and an unknown identifier MUST return `404`.

#### Scenario: Create an account
- GIVEN an authenticated `ADMIN`
- WHEN a new account is created with username, email, role `MEMBER` and a valid password
- THEN the response is `201` with the account projection
- AND the account can sign in with the supplied password

#### Scenario: Duplicate username
- GIVEN an account named `ada`
- WHEN another account is created with the username `ada`
- THEN the response is `409` with `{"error":"username already exists"}`

#### Scenario: Username is immutable
- GIVEN an existing account
- WHEN an update requests a different username
- THEN the response is `400` with `{"error":"username is immutable"}`

#### Scenario: Disabled account
- GIVEN an `ACTIVE` account
- WHEN an `ADMIN` updates its status to `DISABLED`
- THEN the response is `200`
- AND a subsequent sign-in attempt for that account is rejected with `401`

#### Scenario: Delete removes identities
- GIVEN an account linked to one external identity
- WHEN the account is deleted
- THEN the response is `204`
- AND no identity row remains for that account

### Requirement: Roles

The system MUST recognize exactly two roles, `ADMIN` and `MEMBER`. User management endpoints MUST require `ADMIN`. Every other existing endpoint MUST remain available to any authenticated account, whatever its role.

The role used for authorization MUST be read from the stored account, not from the session token, so a role change applies to already-issued sessions.

#### Scenario: Member cannot manage users
- GIVEN a `MEMBER` session
- WHEN any verb of `/api/users` is requested
- THEN the response is `403`

#### Scenario: Member keeps the rest of the product
- GIVEN a `MEMBER` session
- WHEN images, repositories, scans or findings are requested
- THEN the requests succeed as they did before roles existed

#### Scenario: Demotion applies to a live session
- GIVEN a signed-in `ADMIN`
- WHEN another administrator demotes that account to `MEMBER`
- THEN the demoted session is rejected with `401` on its next request
- AND after signing in again it receives `403` from `/api/users`

### Requirement: Administrator guards

The system MUST refuse any change that would remove the last `ACTIVE` `ADMIN` account, and MUST refuse self-modification of role or status and self-deletion. These refusals MUST use `409` with an explicit reason.

#### Scenario: Last administrator
- GIVEN exactly one `ACTIVE` `ADMIN`
- WHEN a request disables, demotes or deletes that account
- THEN the response is `409` with `{"error":"last administrator"}`
- AND the account is unchanged

#### Scenario: Self-demotion
- GIVEN an `ADMIN` acting on their own account
- WHEN the update changes their role or status
- THEN the response is `409` with `{"error":"cannot modify your own account"}`

#### Scenario: Second administrator unlocks changes
- GIVEN two `ACTIVE` `ADMIN` accounts
- WHEN one of them demotes the other
- THEN the response is `200`
- AND one `ACTIVE` `ADMIN` remains

### Requirement: Administrator password reset

The system MUST allow an `ADMIN` to set a new password for another account at `POST /api/users/{id}/password`, applying the same password policy as self-service changes. A successful reset MUST invalidate every existing session of the target account. An `ADMIN` MUST NOT use this endpoint for their own account.

#### Scenario: Reset invalidates target sessions
- GIVEN a signed-in `MEMBER` and an `ADMIN`
- WHEN the `ADMIN` resets the member's password
- THEN the response is `204`
- AND the member's next request is rejected with `401`
- AND the admin's own session keeps working

#### Scenario: Reset with a weak password
- GIVEN an existing account
- WHEN the reset password is shorter than 12 characters
- THEN the response is `400` with `{"error":"password too short"}`
- AND the stored password is unchanged

#### Scenario: Self reset is refused
- GIVEN an `ADMIN`
- WHEN they call the reset endpoint for their own account
- THEN the response is `409` with `{"error":"cannot reset your own password here"}`

### Requirement: User management interface

The single-page application MUST expose a `Users` area to administrators only. The area MUST list accounts with role and status, MUST offer create, edit, reset-password, enable/disable and delete actions, and MUST confirm destructive actions. The `Users` entry MUST be hidden from accounts without the `ADMIN` role, and the route MUST redirect them away.

#### Scenario: Administrator navigates
- GIVEN a signed-in `ADMIN`
- WHEN `/users` is opened
- THEN the account table renders with role and status
- AND a "New user" action is available

#### Scenario: Member navigates directly
- GIVEN a signed-in `MEMBER`
- WHEN `/users` is requested in the browser
- THEN the router redirects to the dashboard
- AND the sidebar does not render the `Users` entry

#### Scenario: Destructive action confirmed
- GIVEN an administrator viewing another account
- WHEN they choose delete
- THEN a confirmation is required before the request is sent
