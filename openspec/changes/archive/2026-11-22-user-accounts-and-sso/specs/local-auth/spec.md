# Delta for local-auth

## MODIFIED Requirements

### Requirement: Local authentication
MUST authenticate all dashboard and API access, hash credentials, secure sessions, and deny anonymous access.

Credentials MUST be verified against the stored PBKDF2 hash only for accounts whose status is `ACTIVE` and that have a local password. A disabled account and an account without a local password MUST both fail with the same `401 invalid credentials` response, so the endpoint does not reveal which accounts exist or how they authenticate.

Sessions MUST be signed, MUST expire after the configured lifetime, MUST be rejected when the account no longer exists, is disabled, or has a session epoch that differs from the token, and MUST carry the authentication source used to create them.

#### Scenario: Successful login
- GIVEN valid local credentials for an `ACTIVE` account
- WHEN a user logs in
- THEN a session opens and views load
- AND the session records `lastLoginAt` for that account

#### Scenario: Anonymous request
- GIVEN no session
- WHEN a protected resource is requested
- THEN the response is `401` with `{"error":"unauthorized"}`

#### Scenario: Disabled account cannot sign in
- GIVEN an account whose status is `DISABLED`
- WHEN the correct password is submitted
- THEN the response is `401` with `{"error":"invalid credentials"}`
- AND no cookie is issued

#### Scenario: Account without a local password
- GIVEN an account provisioned through single sign-on, with no stored hash
- WHEN a password login is attempted
- THEN the response is `401` with `{"error":"invalid credentials"}`

## ADDED Requirements

### Requirement: Self-service password change

A signed-in account with a local password MUST be able to change its own password at `POST /api/auth/password`, supplying the current password and the new one.

The new password MUST satisfy the password policy: 12 to 128 characters, not blank, different from the username when compared case-insensitively, and different from the password currently stored. Every violation MUST return `400` with an explicit reason. A wrong or missing current password MUST return `401`. An account without a local password MUST return `409`.

A successful change MUST re-issue the caller's session cookie in the same response, so the acting browser stays signed in, and MUST invalidate every other session of that account.

#### Scenario: Successful change
- GIVEN a signed-in account with a local password
- WHEN the current password and a valid new password are submitted
- THEN the response is `200`
- AND a fresh session cookie is set
- AND the new password authenticates on the next login

#### Scenario: Wrong current password
- GIVEN a signed-in account
- WHEN the current password is wrong
- THEN the response is `401` with `{"error":"invalid credentials"}`
- AND the stored password is unchanged

#### Scenario: Policy violations
- GIVEN a signed-in account
- WHEN the new password is `short`, or equals the username, or equals the current password
- THEN the response is `400` with `password too short`, `password must differ from username`, or `password must differ from the current password` respectively

#### Scenario: Other sessions end
- GIVEN the same account signed in from two browsers
- WHEN the password is changed from the first browser
- THEN the first browser keeps working with its new cookie
- AND the second browser receives `401` on its next request

#### Scenario: SSO-only account
- GIVEN a signed-in account with no local password
- WHEN a password change is requested
- THEN the response is `409` with `{"error":"account has no local password"}`

### Requirement: Session revocation

Every change with a security impact on an account — password rotation, administrator reset, role change, status change — MUST increment that account's session epoch, and any session token minted earlier MUST be rejected on its next request.

Revocation MUST be evaluated against the stored account, not only against the token, and MUST NOT require a restart or a new deployment.

#### Scenario: Password change revokes
- GIVEN a session minted before a password change
- WHEN the next API request arrives
- THEN the response is `401` with `{"error":"unauthorized"}`

#### Scenario: Role change revokes
- GIVEN a session minted while the account was `ADMIN`
- WHEN the account is demoted to `MEMBER`
- THEN the old session is rejected
- AND a freshly authenticated session is limited to `MEMBER`

#### Scenario: Unrelated accounts are unaffected
- GIVEN two signed-in accounts
- WHEN one of them changes its password
- THEN the other account's session keeps working

### Requirement: Session introspection

`GET /api/auth/me` MUST report the authenticated account's username, role, authentication source, whether a local password exists, and its email when set. The endpoint MUST NOT expose hashes, rosters, or provider tokens.

The single-page application MUST use this response to decide whether to render administrator-only navigation and whether to offer the self-service password form.

#### Scenario: Local session
- GIVEN a session created by password login
- WHEN `GET /api/auth/me` is requested
- THEN the response reports the role, `authSource: "LOCAL"` and `hasPassword: true`

#### Scenario: SSO session
- GIVEN a session created by the provider flow
- WHEN `GET /api/auth/me` is requested
- THEN the response reports `authSource: "OIDC"` and the account's stored role

#### Scenario: Anonymous
- GIVEN no session
- WHEN `GET /api/auth/me` is requested
- THEN the response is `401` with `{"error":"unauthorized"}`
