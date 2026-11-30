# Repository Code Analysis Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Semgrep-based source code analysis for repositories, including configuration, queued jobs, findings, history, and repository detail UI.

**Architecture:** Add code-source fields to `Repository`, separate `CodeAnalysisJob` and `CodeAnalysisFinding` entities, and an async backend service that clones Git, runs `semgrep --json`, normalizes findings, and persists the result. The Repository detail page will own the code-analysis controls and deep-link each finding through `?analysisFindingId=`.

**Tech Stack:** Java 21, Quarkus REST/Panache, PostgreSQL/SQLite Flyway, Semgrep CLI, Git CLI, Vue 3, TypeScript, Playwright/Vitest.

**Spec:** User request in this session plus the existing repository and scan visibility conventions in `openspec/specs/repository-connections/spec.md` and `openspec/specs/scan-job-visibility/spec.md`.

## Global Constraints

- The code analyzer MUST be Semgrep CLI, not AI-generated analysis.
- Every repository MAY have a separate Git URL and branch; the existing registry URL remains registry-only.
- Credentials for private Git repositories MUST be encrypted at rest and MUST never be returned by API responses.
- Job and finding identifiers MUST use the existing SQLite/PostgreSQL `IDENTITY` conventions.
- HTTP paths MUST remain under `/api/repositories/{id}/code-analysis`.
- Frontend navigation MUST use real `RouterLink` elements for analyzable findings.
- No explicit `any` types are allowed in frontend TypeScript/Vue code.
- The implementation MUST keep existing image association and registry catalog behavior intact.

## Review Focus

- Missing or invalid Git URL/branch: `POST` MUST return `400` with an `ErrorResponse` and MUST not queue a job.
- Private credentials and secrets: no credential, token, or clone command containing a secret may appear in API responses, logs, or raw reports.
- Clone/check-out failures: the job MUST end `FAILED` with a scanner diagnostic, not remain `RUNNING`.
- Semgrep partial or malformed output: valid JSON findings are persisted; malformed JSON and nonzero non-finding exits become explicit failures.
- Unsafe repository deletion: deleting a repository MUST cascade only its code-analysis jobs/findings and preserve unrelated image findings.

---

### Task 1: Add code-source persistence and repository API contracts

**Files:**
- Modify: `backend/src/main/java/io/tidecheck/domain/Repository.java`
- Modify: `backend/src/main/java/io/tidecheck/repository/RepositoryService.java`
- Modify: `backend/src/main/java/io/tidecheck/api/RepositoryResource.java`
- Modify: `backend/src/main/java/io/tidecheck/mapper/EntityMapper.java`
- Modify: `frontend/src/api/types.ts`
- Modify: `frontend/src/stores/repositories.ts`
- Create: `backend/src/main/resources/db/migration/postgresql/V2__code_source_and_analysis.sql`
- Create: `backend/src/main/resources/db/migration/sqlite/V2__code_source_and_analysis.sql`
- Test: `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java`

**Interfaces:**
- Consumes: `RepositoryService.CreateRepository`
- Produces:
  - `RepositoryView.codeSourceUrl: String | null`
  - `RepositoryView.codeSourceBranch: String`
  - `RepositoryView.codeSourceConfigured: boolean`
  - `RepositoryService.CodeSourceUpdate`
  - `PUT /api/repositories/{id}/code-source`

- [ ] **Step 1: Add failing integration assertions that repository update stores and returns code source metadata without secrets**

```java
Map<String, Object> request = Map.of(
    "name", "Acme Source",
    "url", "https://registry.acme.test",
    "repositoryType", "GENERIC",
    "codeSourceUrl", "https://github.com/acme/source.git",
    "codeSourceBranch", "main",
    "codeCredential", "token"
);

given().cookie("tidecheck_session", adminCookie())
    .contentType("application/json")
    .body(request)
    .when().put("/api/repositories/1")
    .then()
    .statusCode(200)
    .body("codeSourceUrl", equalTo("https://github.com/acme/source.git"))
    .body("codeSourceBranch", equalTo("main"))
    .body("codeSourceConfigured", equalTo(true))
    .body("$", not(hasKey("codeCredential")));
```

- [ ] **Step 2: Run the focused integration test and verify it fails for missing code-source fields**

Run: `mvn test -Pintegration -Dtest=ApiIntegrationTest#repositoryCodeSourceContract`
Expected: FAIL because `codeSourceUrl`/`codeSourceBranch` do not exist.

- [ ] **Step 3: Add repository columns and `CodeSourceUpdate` with URL/branch/credential validation**

Add columns `code_source_url`, `code_source_branch`, and `code_source_credentials_encrypted` to both migration dialects. Keep `code_source_branch` default `main`.

Implement `RepositoryService.updateCodeSource(Long id, CodeSourceUpdate request)` and return metadata only. Validate HTTP(S) or SSH Git URLs without making network calls.

- [ ] **Step 4: Add mapper and API response code for `PUT /api/repositories/{id}/code-source`**

Produce `200` with repository code-source metadata and `400`/`404` using `ErrorResponse`.

- [ ] **Step 5: Run the focused test and verify it passes**

Run: `mvn test -Pintegration -Dtest=ApiIntegrationTest#repositoryCodeSourceContract`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add backend/src/main backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java frontend/src/api/types.ts frontend/src/stores/repositories.ts
git commit -m "feat: add repository code source configuration"
```

### Task 2: Add code-analysis jobs and Semgrep execution

**Files:**
- Create: `backend/src/main/java/io/tidecheck/domain/CodeAnalysisJob.java`
- Create: `backend/src/main/java/io/tidecheck/domain/CodeAnalysisFinding.java`
- Create: `backend/src/main/java/io/tidecheck/codeanalysis/CodeAnalysisService.java`
- Create: `backend/src/main/java/io/tidecheck/codeanalysis/SemgrepAdapter.java`
- Create: `backend/src/main/java/io/tidecheck/codeanalysis/GitSourceCheckout.java`
- Modify: `backend/src/main/java/io/tidecheck/api/RepositoryResource.java`
- Modify: `backend/pom.xml`
- Test: `backend/src/test/java/io/tidecheck/codeanalysis/SemgrepAdapterTest.java`
- Test: `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java`

**Interfaces:**
- Produces:
  - `CodeAnalysisJobView(id, status, branch, commit, startedAt, finishedAt, errorMessage, findingCounts)`
  - `CodeAnalysisFindingView(id, ruleId, severity, filePath, startLine, endLine, message, codeSnippet)`
  - `POST /api/repositories/{id}/code-analysis`
  - `GET /api/repositories/{id}/code-analysis`
  - `GET /api/repositories/{id}/code-analysis/{jobId}`

- [ ] **Step 1: Write a unit test for Semgrep JSON normalization**

Assert a Semgrep result becomes `ruleId`, normalized severity, relative file path, line range, message, and snippet; ignore malformed entries and cap text fields to existing diagnostic limits.

- [ ] **Step 2: Run the unit test and verify it fails because `SemgrepAdapter` does not exist**

Run: `mvn test -Dtest=SemgrepAdapterTest`
Expected: FAIL.

- [ ] **Step 3: Implement `SemgrepAdapter` and `GitSourceCheckout` with bounded process execution**

`GitSourceCheckout.checkout(url, branch, credential)` clones into a temporary directory and removes it after analysis. `SemgrepAdapter.run(directory)` executes `semgrep --json --no-git-ignore .` and parses stdout.

- [ ] **Step 4: Add jobs/findings persistence and queue service**

Create one job row at `QUEUED`, execute in an async worker, persist `RUNNING/COMPLETED/FAILED`, and persist one `CodeAnalysisFinding` per normalized Semgrep result. Job-level failures use `git: ...`, `semgrep: ...`, or `interrupted: ...` diagnostics.

- [ ] **Step 5: Add resource endpoints and OpenAPI response schemas**

Start returns `202` with `CodeAnalysisJobView`; list returns `PageView<CodeAnalysisJobView>`; detail returns job plus findings.

- [ ] **Step 6: Add integration assertions for valid start, invalid config, and job history**

Run: `mvn test -Pintegration -Dtest=ApiIntegrationTest#codeAnalysisContracts`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add backend/src/main backend/src/test
git commit -m "feat: add semgrep code analysis jobs"
```

### Task 3: Bundle Semgrep and Git in the runtime

**Files:**
- Modify: `docker/Dockerfile`
- Modify: `docker-compose.example.yml`
- Modify: `backend/src/main/resources/application.properties`
- Test: `docker/Dockerfile` build

**Interfaces:**
- Consumes: `TIDECHECK_CODE_ANALYSIS_TIMEOUT`, `TIDECHECK_CODE_ANALYSIS_MAX_FILE_BYTES`
- Produces: `semgrep` and `git` available on `PATH`

- [ ] **Step 1: Add runtime configuration properties**

Add defaults for 10-minute analysis timeout and 500 MB maximum checkout size. Do not expose credentials in process arguments or environment logs.

- [ ] **Step 2: Install pinned Git/Semgrep runtime dependencies in the Docker image**

Add Git and Semgrep `1.144.0` to `docker/Dockerfile`; keep the app process unprivileged. Pass the version through a Docker build argument named `SEMGREP_VERSION` with default `1.144.0`.

- [ ] **Step 3: Build the image and verify both executables**

Run: `docker build -f docker/Dockerfile -t tidecheck:code-analysis-test .`
Expected: build succeeds.

Run: `docker run --rm tidecheck:code-analysis-test sh -c 'git --version && semgrep --version'`
Expected: both versions printed.

- [ ] **Step 4: Commit**

```bash
git add docker/Dockerfile docker-compose.example.yml backend/src/main/resources/application.properties
git commit -m "feat: bundle git and semgrep runtime"
```

### Task 4: Add repository code-analysis UI

**Files:**
- Modify: `frontend/src/api/types.ts`
- Modify: `frontend/src/stores/repositories.ts`
- Modify: `frontend/src/views/RepositoryDetailView.vue`
- Create: `frontend/src/components/repositories/CodeSourceSettingsCard.vue`
- Create: `frontend/src/components/repositories/CodeAnalysisHistorySheet.vue`
- Modify: `frontend/src/i18n/schema.ts`
- Modify: `frontend/src/i18n/locales/en.ts`
- Modify: `frontend/src/i18n/locales/es.ts`
- Test: `frontend/tests/unit/views.spec.ts`
- Test: `frontend/tests/e2e/workflows.spec.ts`

**Interfaces:**
- Produces:
  - `CodeSourceView`
  - `CodeAnalysisJobView`
  - `CodeAnalysisFindingView`
  - `runCodeAnalysis(id): Promise<CodeAnalysisJobView>`

- [ ] **Step 1: Add failing unit tests for code-source form, start action, job history, and finding deep link**

Assert `/repositories/1` shows associated images and an `Analyze code` action; clicking it calls `POST /repositories/1/code-analysis` and opens the history sheet.

- [ ] **Step 2: Run unit tests and verify they fail before components are implemented**

Run: `npx vitest run --coverage.enabled=false tests/unit/views.spec.ts`
Expected: FAIL.

- [ ] **Step 3: Implement typed API/store models and code-source card**

The card collects Git URL, branch, credential, and `clearCredential`; credential is write-only and never rendered.

- [ ] **Step 4: Add `Analyze code`, status polling, job history, and findings sheet**

Use real links for finding entries and preserve `analysisFindingId` in the route query.

- [ ] **Step 5: Add E2E coverage for start/history/navigation**

Assert the repository detail URL remains real, the scan is queued, and an analysis finding opens in a sheet with `?analysisFindingId=`.

- [ ] **Step 6: Run unit/E2E/build**

Run: `npm run build`
Run: `npx vitest run --coverage.enabled=false tests/unit/views.spec.ts`
Run: `npm run test:e2e -- --grep 'repository code analysis'`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add frontend/src frontend/tests
git commit -m "feat: add repository code analysis UI"
```

### Task 5: Integrate code findings with the triage area

**Files:**
- Modify: `backend/src/main/java/io/tidecheck/api/RepositoryResource.java`
- Modify: `frontend/src/views/VulnerabilitiesView.vue`
- Modify: `frontend/src/components/vulnerabilities/FindingDetailSheet.vue`
- Modify: `frontend/src/api/types.ts`
- Test: `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java`
- Test: `frontend/tests/e2e/workflows.spec.ts`

**Interfaces:**
- Produces: `GET /api/code-findings`, paginated code findings with repository and file metadata.

- [ ] **Step 1: Add failing integration/E2E assertions for code findings**

Assert code findings appear in Vulnerabilities with repository, file path, line, rule ID, severity, and status.

- [ ] **Step 2: Implement code-finding status/projection API**

Reuse `FindingStatus`; expose the code findings through a separate endpoint rather than inserting them into container scan findings.

- [ ] **Step 3: Add a code-analysis filter/tab or source badge without changing existing findings behavior**

The existing Findings tab remains unchanged. Code findings have a source badge and repository/file metadata.

- [ ] **Step 4: Run integration and E2E tests**

Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add backend/src/main frontend/src frontend/tests
git commit -m "feat: surface repository code findings"
```

### Task 6: Full verification and documentation

**Files:**
- Modify: `README.md`
- Modify: `docs/configuration.md`
- Modify: `backend/src/test/java/io/tidecheck/api/ApiIntegrationTest.java`
- Test: full backend integration profile
- Test: full frontend unit/E2E suite

- [ ] **Step 1: Document Git URL, branch, credential, Semgrep runtime, limits, and diagnostics**

- [ ] **Step 2: Run frontend lint**

Run: `npm run lint`
Expected: PASS with no explicit `any`.

- [ ] **Step 3: Run frontend build/unit/E2E**

Run: `npm run build`
Run: `npm run test:unit`
Run: `npm run test:e2e`

- [ ] **Step 4: Run backend integration suite**

Run: `mvn verify -Pintegration`
Expected: PASS with SQLite.

- [ ] **Step 5: Audit OpenAPI**

Verify every 200/201/202/204/400/404 code analysis response has the correct schema and no success JSON schema is empty.

- [ ] **Step 6: Commit**

```bash
git add README.md docs backend/src/test frontend
git commit -m "docs: document repository code analysis"
```
