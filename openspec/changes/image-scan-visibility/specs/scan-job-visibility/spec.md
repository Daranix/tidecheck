# Delta for scan-job-visibility

## ADDED Requirements

### Requirement: Image scan overview

The system MUST expose a read model that lists every `ACTIVE` image with its reference, architecture, source type, total scan count, and its most recent scan job. The read model MUST be available at `GET /api/scans/overview` to authenticated sessions and MUST NOT change the existing `/api/images` contract.

The most recent job MUST be the job with the highest identifier for that image. Images without jobs MUST be returned with `scanCount: 0` and `lastJob: null`.

#### Scenario: Image never scanned
- GIVEN an active image with no scan jobs
- WHEN the overview is requested
- THEN the image appears with `scanCount: 0` and `lastJob: null`
- AND the UI renders an explicit "never scanned" state instead of a status badge

#### Scenario: Multiple scans for one image
- GIVEN an image with one `COMPLETED` job and a newer `FAILED` job
- WHEN the overview is requested
- THEN exactly one entry is returned for that image
- AND `lastJob` is the newer `FAILED` job
- AND `scanCount` is `2`

#### Scenario: Anonymous access
- GIVEN no session cookie
- WHEN `GET /api/scans/overview` is requested
- THEN the response is `401` with `{"error":"unauthorized"}`

### Requirement: Per-image scan history

The system MUST expose every scan job for a given image, newest first, at `GET /api/scans?imageId={id}&limit={n}`. The endpoint MUST accept an optional `limit` between 1 and 200 (default 100) and MUST return the same job projection used by the Dashboard recent-scans list.

An unknown `imageId` MUST return `404` with `{"error":"image not found"}`. An existing image without jobs MUST return `200` with an empty array.

#### Scenario: History ordered newest first
- GIVEN three jobs for the same image created in sequence
- WHEN history is requested for that image
- THEN all three jobs are returned
- AND they are ordered by descending identifier

#### Scenario: History limited to the requested image
- GIVEN jobs for image A and image B
- WHEN history is requested with `imageId` of image A
- THEN only image A jobs are returned

#### Scenario: Unknown image
- GIVEN no image with identifier 999
- WHEN history is requested with `imageId=999`
- THEN the response is `404` with `{"error":"image not found"}`

### Requirement: Failure diagnostics

Every scan job MUST expose a human-readable diagnostic message when it fails. Each scanner failure MUST identify the scanner and the cause (for example `trivy: failed with exit code 1: <stderr>`). Job-level failures MUST use explicit causes such as `image not found`, `unable to persist results: <reason>`, or `interrupted: application restarted before the scan finished`.

Multiple causes MUST be joined with ` | `. Each cause MUST have ANSI escape sequences removed, whitespace collapsed, and MUST be capped at 500 characters. A job with at least one successful scanner MUST remain `COMPLETED` even when another scanner fails; a job where every scanner fails MUST be `FAILED`.

#### Scenario: All scanners fail
- GIVEN a queued job whose only scanner throws an error
- WHEN the job is executed
- THEN the job status is `FAILED`
- AND its diagnostic message contains the scanner name and the cause

#### Scenario: Partial failure
- GIVEN a queued job with one successful scanner and one failing scanner
- WHEN the job is executed
- THEN the job status is `COMPLETED`
- AND its diagnostic message contains the failing scanner cause

#### Scenario: Oversized scanner output
- GIVEN a scanner that writes more than 500 characters of stderr
- WHEN the job is executed
- THEN the persisted cause is capped at 500 characters
- AND the full output remains available in the raw report artifact

### Requirement: Interrupted job recovery

On application start, the system MUST mark every job still in `RUNNING` as `FAILED`, set its `finished_at`, and record the diagnostic `interrupted: application restarted before the scan finished`. Recovery MUST NOT delete the job or its findings.

#### Scenario: Restart during a scan
- GIVEN a job persisted as `RUNNING`
- WHEN the application starts
- THEN the job status becomes `FAILED`
- AND `finishedAt` is set
- AND the diagnostic message states that the application restarted

### Requirement: Vulnerabilities image tab

The Vulnerabilities area MUST present two tabs: `Findings` (existing list and filters, unchanged) and `Images` (image scan overview). The selected tab SHOULD be reflected in the URL as `?tab=images` so refresh and deep links preserve it.

The Images tab MUST replicate the image listing columns (reference, architecture, source) and MUST add last scan status, last scan timestamp, duration, and total scan count. When the latest job is `FAILED`, the tab MUST show the failure reason inline and MUST offer access to the complete message through the per-image history.

#### Scenario: Findings behavior preserved
- GIVEN a user opens Vulnerabilities without a `tab` query parameter
- WHEN the page renders
- THEN the Findings tab is selected
- AND severity, status, image and search filters behave exactly as before

#### Scenario: Deep link to the image tab
- GIVEN the URL `/vulnerabilities?tab=images`
- WHEN the page renders
- THEN the Images tab is selected
- AND the scan overview is loaded immediately

#### Scenario: Failed latest scan is visible
- GIVEN an image whose latest job is `FAILED` with a diagnostic message
- WHEN the Images tab renders
- THEN the row shows a `FAILED` badge and the truncated reason
- AND opening the row history shows the complete reason

### Requirement: Live scan status refresh

The Images tab MUST provide a manual refresh action. While at least one image's latest job is `QUEUED` or `RUNNING`, the page SHOULD refresh the overview automatically at a bounded interval, and MUST stop polling once no latest job is active.

#### Scenario: Active scan completes
- GIVEN the overview contains a `RUNNING` latest job
- WHEN the job finishes and the next refresh occurs
- THEN the row shows the terminal status without a full page reload

#### Scenario: No active scans
- GIVEN every latest job is `COMPLETED` or `FAILED`
- WHEN the Images tab stays open
- THEN no periodic overview requests are issued
