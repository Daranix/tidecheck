# Delta for finding-explanation

## ADDED Requirements

### Requirement: Explanation endpoint

`POST /api/findings/{id}/explain` MUST require an authenticated session, MUST accept no request body, and MUST stream a plain-text explanation of the finding identified by `{id}`. The prompt MUST be built on the server from the stored finding, its scan job, and the image reference; the client MUST NOT be able to supply prompt text or model parameters.

The endpoint MUST return `404 {"error":"finding not found"}` for an unknown identifier and `409 {"error":"ai provider is not configured"}` when `mode=none`. It MUST NOT modify the finding, its status, or any other persisted state.

#### Scenario: Streamed explanation
- GIVEN a configured provider and an existing finding
- WHEN `POST /api/findings/42/explain` is called
- THEN the response is `200` with `Content-Type: text/plain; charset=utf-8`
- AND the body arrives incrementally as the model produces text

#### Scenario: Unknown finding
- GIVEN no finding with identifier 999
- WHEN the endpoint is called
- THEN the response is `404` with `{"error":"finding not found"}`
- AND no upstream request is made

#### Scenario: Provider disabled
- GIVEN `mode=none`
- WHEN the endpoint is called for an existing finding
- THEN the response is `409` with `{"error":"ai provider is not configured"}`

#### Scenario: No side effects
- GIVEN a finding with status `OPEN`
- WHEN its explanation completes
- THEN its status is still `OPEN`
- AND no row is written for the explanation

### Requirement: Explanation prompt contract

The server-owned prompt MUST instruct the model to use only the supplied scanner fields, MUST forbid inventing CVSS scores, exploit availability, or advisory text, MUST request a short structured answer covering meaning, impact, exploitation in general terms, and concrete remediation, and MUST be capped in length.

#### Scenario: Insufficient scanner detail
- GIVEN a finding whose `detail` is null
- WHEN the explanation is generated
- THEN the prompt states that the detail is unavailable
- AND the model is asked to say what information is missing instead of inventing it

### Requirement: Explain affordance

Every finding row in Vulnerabilities and in Image Detail MUST expose an `Explain` action, and the finding detail sheet MUST render the explanation. The action MUST be hidden when `capabilities.findingExplanation` is `false`. While streaming, the UI MUST offer `Stop`; after completion it MUST offer `Regenerate`; a failure MUST surface a readable error without losing the finding.

#### Scenario: Explain from the table
- GIVEN a configured provider and a findings table
- WHEN the operator activates `Explain` on a row
- THEN the explanation panel opens for that finding
- AND the streamed text appears progressively

#### Scenario: Provider not configured
- GIVEN `mode=none`
- WHEN the findings table renders
- THEN no `Explain` action is present
- AND the detail sheet shows no explanation panel

#### Scenario: Stop and regenerate
- GIVEN an explanation is streaming
- WHEN the operator stops it
- THEN the stream is aborted and the partial text remains visible
- AND `Regenerate` restarts the request

#### Scenario: Session cache
- GIVEN an explanation completed for a finding
- WHEN the operator reopens that finding in the same session
- THEN the cached text is shown without a new request
- AND `Regenerate` still forces a new request

### Requirement: Advisory labelling

The explanation MUST be presented as AI-generated, advisory content and MUST NOT be presented as scanner output or as an authoritative severity assessment.

#### Scenario: Visual distinction
- GIVEN a rendered explanation
- WHEN the operator reads the panel
- THEN a visible label identifies it as AI-generated and advisory
- AND the original scanner detail remains available unchanged
