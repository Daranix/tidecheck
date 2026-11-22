# Delta for settings

## ADDED Requirements

### Requirement: Settings read model

The system MUST expose `GET /api/settings` to every authenticated session. The response MUST contain `general`, `ai`, and `capabilities` objects and MUST NOT contain any secret value. A missing stored value MUST fall back to the documented code default rather than failing the request.

#### Scenario: Fresh deployment
- GIVEN a deployment with no `app_settings` rows
- WHEN `GET /api/settings` is requested by an authenticated operator
- THEN `general.defaultScanners` is `["trivy","grype"]`
- AND `ai.mode` is `"none"`
- AND `capabilities.aiChat` is `false`

#### Scenario: Secrets are masked
- GIVEN an administrator stored an API key
- WHEN `GET /api/settings` is requested
- THEN `ai.apiKeyConfigured` is `true`
- AND the response contains no `apiKey` field and no substring of the stored key

#### Scenario: Anonymous access
- GIVEN no session cookie
- WHEN `GET /api/settings` is requested
- THEN the response is `401` with `{"error":"unauthorized"}`

### Requirement: General settings

The system MUST persist the default scanner selection used by manual scans and schedule creation. A write MUST be rejected with `400` when the list is empty or contains an unsupported scanner, and MUST include a `fields` entry naming `defaultScanners`. The stored value MUST survive a restart.

#### Scenario: Valid update
- GIVEN a signed-in `ADMIN`
- WHEN `PUT /api/settings/general` is called with `["trivy"]`
- THEN the response is `200`
- AND the next `GET /api/settings` reports `["trivy"]`

#### Scenario: Unsupported scanner
- GIVEN a signed-in `ADMIN`
- WHEN `PUT /api/settings/general` is called with `["nmap"]`
- THEN the response is `400`
- AND `fields.defaultScanners` explains the rejection
- AND the previous value is unchanged

#### Scenario: Default applied to a new scan
- GIVEN `scan.defaultScanners` is `["trivy"]`
- WHEN an operator opens the manual scan sheet
- THEN `trivy` is preselected and no other scanner is preselected

### Requirement: Settings area

The SPA MUST expose an authenticated `/settings` route linked from the sidebar. It MUST group configuration into `General`, `AI Provider`, `Appearance`, and `About`, and MUST be reachable by every role. Only administrators MAY change values; the API remains the authority.

#### Scenario: Route and navigation
- GIVEN a signed-in operator
- WHEN the sidebar renders
- THEN a `Settings` entry is present and navigates to `/settings`

#### Scenario: Appearance is not duplicated state
- GIVEN the settings page is open
- WHEN the operator switches the theme or locale there
- THEN the same preference used by the sidebar toggles changes
- AND no new persistence key is introduced

#### Scenario: Read-only for members
- GIVEN a signed-in `MEMBER`
- WHEN the settings page renders
- THEN the General and AI Provider forms are disabled
- AND no save request can be issued from the UI
