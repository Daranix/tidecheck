# Delta for ai-provider

## ADDED Requirements

### Requirement: Provider modes

The system MUST support exactly three AI provider modes: `none`, `builtin`, and `openai-compatible`. `none` disables the feature. `builtin` selects the shipped deterministic local agent and requires no endpoint. `openai-compatible` requires an `http(s)` endpoint and a non-blank model identifier. Invalid combinations MUST be rejected with `400` and a field-level error.

#### Scenario: OpenAI-compatible without an endpoint
- GIVEN a signed-in `ADMIN`
- WHEN `PUT /api/settings/ai` is called with `mode=openai-compatible` and an empty endpoint
- THEN the response is `400`
- AND `fields.endpoint` explains the requirement
- AND the previous configuration is unchanged

#### Scenario: Built-in mode
- GIVEN `mode=builtin`
- WHEN the settings are read
- THEN `capabilities.aiChat` is `true`
- AND no endpoint or key is required

#### Scenario: Disabled mode
- GIVEN `mode=none`
- WHEN the settings are read
- THEN `capabilities.aiChat` is `false`

### Requirement: Provider secret handling

The provider API key MUST be write-only. It MUST NOT appear in any response body, log line, or frontend bundle. A request that omits `apiKey` MUST preserve the stored key; `clearApiKey=true` MUST delete it. The read model MUST expose only `apiKeyConfigured`.

#### Scenario: Key preserved on unrelated edit
- GIVEN a stored API key
- WHEN `PUT /api/settings/ai` changes only the model
- THEN the stored key is unchanged
- AND `apiKeyConfigured` remains `true`

#### Scenario: Key cleared explicitly
- GIVEN a stored API key
- WHEN `PUT /api/settings/ai` is called with `clearApiKey=true`
- THEN `apiKeyConfigured` becomes `false`
- AND the next `GET /api/settings` contains no key material

### Requirement: AI Chat availability

AI Chat MUST be presented as available only when `mode != none`. When unavailable, the sidebar MUST NOT render the AI Chat entry, a direct navigation to `/ai-chat` MUST redirect to the dashboard, and the chat view MUST NOT send a completion request.

#### Scenario: No provider configured
- GIVEN `mode=none`
- WHEN any authenticated page renders
- THEN the sidebar contains no AI Chat entry
- AND navigating to `/ai-chat` lands on the dashboard

#### Scenario: Provider configured later
- GIVEN an administrator switches from `mode=none` to `openai-compatible`
- WHEN the settings store refreshes
- THEN the AI Chat entry appears without a full page reload
- AND `/ai-chat` becomes reachable

#### Scenario: Availability fails closed while loading
- GIVEN settings have not loaded yet
- WHEN the sidebar renders
- THEN AI Chat is hidden rather than shown optimistically

### Requirement: Streaming completion proxy

`POST /api/ai/chat/completions` MUST require an authenticated session and MUST forward the request only to the administrator-configured endpoint. It MUST overwrite the request `model` with the configured model, force `stream: true`, inject the stored key server-side, and stream the upstream SSE response back. It MUST NOT forward a client-supplied `Authorization` header. When the provider is disabled it MUST return `409 {"error":"ai provider is not configured"}`; when the upstream fails before streaming it MUST return `502` with a sanitized message.

#### Scenario: Model is pinned
- GIVEN a configured model `gpt-4o-mini`
- WHEN a client posts a completion body requesting `gpt-4o`
- THEN the upstream request carries `model=gpt-4o-mini`
- AND the client cannot change the model from the browser

#### Scenario: Key never leaves the server
- GIVEN a configured API key
- WHEN the proxy forwards a request
- THEN the key is present only in the upstream `Authorization` header
- AND no response header or body contains it

#### Scenario: Provider disabled
- GIVEN `mode=none`
- WHEN `POST /api/ai/chat/completions` is called
- THEN the response is `409` with `{"error":"ai provider is not configured"}`
- AND no upstream request is made

#### Scenario: Upstream rejects the request
- GIVEN an upstream that answers `401` before any event
- WHEN the proxy forwards a completion
- THEN the client receives `502`
- AND the message is a fixed, sanitized string

### Requirement: Connection test

`POST /api/settings/ai/test` MUST be administrator-only and MUST probe the configured endpoint with a bounded timeout. A failed probe MUST return `200` with `{"ok":false,"error":"…"}` rather than a server error, and MUST NOT echo the API key.

#### Scenario: Reachable provider
- GIVEN a reachable endpoint and a valid key
- WHEN an administrator runs the test
- THEN the response is `200` with `ok=true` and a latency in milliseconds

#### Scenario: Rejected key
- GIVEN an endpoint that answers `401`
- WHEN an administrator runs the test
- THEN the response is `200` with `ok=false` and a readable reason
- AND the reason contains no key material
