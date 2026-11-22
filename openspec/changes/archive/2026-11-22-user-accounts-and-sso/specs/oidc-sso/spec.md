# Delta for oidc-sso

## ADDED Requirements

### Requirement: Provider configuration

The system MUST support exactly one OpenID Connect provider, configured through `TIDECHECK_OIDC_ENABLED`, `TIDECHECK_OIDC_ISSUER_URL`, `TIDECHECK_OIDC_CLIENT_ID` and `TIDECHECK_OIDC_CLIENT_SECRET`, and MUST use the authorization code flow with state, nonce and PKCE handled by the OIDC client.

The provider MUST be disabled by default. When disabled, the application MUST start without contacting the provider, MUST NOT redirect any request to it, and MUST report SSO as unavailable at `GET /api/auth/config`. When enabled, the application MUST refuse to start if any required value is missing.

`GET /api/auth/config` MUST be reachable without a session and MUST return `{ "ssoEnabled": boolean, "providerName": string }`.

#### Scenario: Disabled by default
- GIVEN no `TIDECHECK_OIDC_*` variable is set
- WHEN the application starts and `/api/auth/config` is requested
- THEN the response is `{ "ssoEnabled": false, "providerName": "..." }`
- AND no discovery request is made
- AND `GET /api/auth/oidc/login` returns `401` without a redirect

#### Scenario: Half-configured provider
- GIVEN `TIDECHECK_OIDC_ENABLED=true` and a blank client secret
- WHEN the application starts
- THEN startup fails with a message naming the missing value

#### Scenario: Enabled provider
- GIVEN a complete provider configuration
- WHEN `/api/auth/config` is requested
- THEN `ssoEnabled` is `true` and `providerName` is the configured display name

### Requirement: SSO sign-in initiation

The system MUST start the authorization code flow at `GET /api/auth/oidc/login`. An anonymous request MUST be redirected to the provider's authorization endpoint; an already authenticated request MUST complete locally without an additional redirect to the provider.

The callback URI registered at the provider MUST be `<base>/api/auth/oidc/callback`.

#### Scenario: Anonymous operator signs in
- GIVEN SSO is enabled and no local session exists
- WHEN `/api/auth/oidc/login` is requested
- THEN the browser is redirected to the provider with a state, nonce and PKCE challenge

#### Scenario: Provider rejects authentication
- GIVEN SSO is enabled
- WHEN the provider returns an error instead of a code
- THEN the browser lands on `/login?error=sso`
- AND no local session cookie is issued

### Requirement: Identity resolution

The system MUST map an authenticated provider identity to exactly one local account, using the following order:

1. an existing `(issuer, subject)` link;
2. when `tidecheck.oidc.link-by-email` is enabled, an account whose email matches the token email **and** whose `email_verified` claim is `true`, if that account has no existing link for the provider;
3. when `tidecheck.oidc.jit-provision` is enabled, a newly created `MEMBER` account;
4. otherwise, denial.

The issuer MUST be the token's `iss` claim and MUST match the configured provider. Linking MUST NOT match on username. Provisioned accounts MUST have no local password. Provisioned usernames MUST be derived from `preferred_username`, then the email local part, then the subject, MUST be reduced to `[A-Za-z0-9._-]`, and MUST be suffixed to stay unique.

#### Scenario: Returning identity
- GIVEN an account already linked to the provider subject
- WHEN that identity signs in again
- THEN the same account is used
- AND no new account is created

#### Scenario: Verified email links a local account
- GIVEN an account `ada` with email `ada@acme.test` and no provider link
- AND `link-by-email` is enabled
- WHEN the token reports `ada@acme.test` with `email_verified: true`
- THEN `ada` is used and the link is stored

#### Scenario: Unverified email does not link
- GIVEN the same account
- WHEN the token reports the same email with `email_verified: false`
- THEN no link is created
- AND resolution falls through to provisioning or denial

#### Scenario: Just-in-time provisioning
- GIVEN `jit-provision` is enabled and an unknown identity with `preferred_username: ada`
- WHEN the identity signs in
- THEN an `ACTIVE` `MEMBER` account named `ada` is created without a local password
- AND the link `(issuer, subject)` points at it

#### Scenario: Username collision during provisioning
- GIVEN an existing account named `ada` not linked to the provider
- WHEN an unknown identity also resolves to `ada`
- THEN a distinct username such as `ada-2` is used
- AND the existing account is untouched

#### Scenario: Provisioning disabled
- GIVEN `jit-provision` is disabled and an unknown identity
- WHEN the identity signs in
- THEN the browser lands on `/login?error=not_provisioned`
- AND no account is created

#### Scenario: Disabled local account
- GIVEN an `ACTIVE` provider link whose local account is `DISABLED`
- WHEN that identity signs in
- THEN the browser lands on `/login?error=account_disabled`
- AND no session cookie is issued

#### Scenario: Foreign issuer
- GIVEN a token whose `iss` does not match the configured issuer
- WHEN the callback is processed
- THEN the request is rejected before any account resolution occurs

### Requirement: Local session issuance

A successful SSO sign-in MUST issue the same local session cookie used by password authentication, with the session source recorded as `OIDC`. The system MUST NOT persist provider access or refresh tokens, MUST NOT expose provider tokens to the single-page application, and MUST apply the same session lifetime, cookie flags and revocation rules as local sessions.

`GET /api/auth/me` MUST report `authSource: "OIDC"` for such sessions and `hasPassword: false` when the account has no local password.

#### Scenario: SPA receives a local session
- GIVEN a successful provider exchange for a mapped account
- WHEN the browser returns to the application
- THEN a `tidecheck_session` cookie is set
- AND `/api/auth/me` reports the account with `authSource: "OIDC"`
- AND no provider token appears in the response body or any cookie

#### Scenario: Role is honoured after SSO
- GIVEN an `ADMIN` account signed in through SSO
- WHEN `/api/users` is requested
- THEN the request succeeds
- AND a `MEMBER` signed in the same way still receives `403`

#### Scenario: No local password for provisioned accounts
- GIVEN an account created by provisioning
- WHEN `POST /api/auth/password` is requested
- THEN the response is `409` with `{"error":"account has no local password"}`

#### Scenario: Local sign-out
- GIVEN a session created through SSO
- WHEN `POST /api/auth/logout` is requested
- THEN the local cookie is cleared
- AND the provider session is intentionally not terminated

### Requirement: SSO entry point in the sign-in screen

The sign-in screen MUST show a single-sign-on action only when `/api/auth/config` reports `ssoEnabled: true`. The action MUST navigate to `/api/auth/oidc/login` as a top-level browser navigation so the cookie set by the backend is applied.

The screen MUST surface `not_provisioned`, `account_disabled` and `sso` failures from the `error` query parameter as distinct translated messages, and MUST keep the local username/password form available in every mode.

#### Scenario: SSO enabled
- GIVEN `ssoEnabled: true` with the provider name `Company SSO`
- WHEN the sign-in screen renders
- THEN an action labelled with `Company SSO` is visible
- AND the local credentials form is still present

#### Scenario: SSO disabled
- GIVEN `ssoEnabled: false`
- WHEN the sign-in screen renders
- THEN no single-sign-on action is visible

#### Scenario: Failure reasons
- GIVEN the browser lands on `/login?error=not_provisioned`
- WHEN the screen renders
- THEN the operator sees an explanation that their identity is not provisioned
- AND the local credentials form is still usable
